package com.dsh.shell

import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import javax.net.ssl.SSLSocket

/**
 * FR-SHK-3 (PRD 6.6) · ADB 自连接通道（无线调试）：mDNS 发现 TCP 端口 → SPAKE2 配对 →
 * 配对后自动连接（ADB 协议 over TLS）→ 空闲 3 分钟自动断开。6 态状态机：Unsupported /
 * NotPaired / Off / Connecting / Ready / Unreachable。移植自 DSH-Android
 * core/platform/adb/LocalAdb.kt（Apache-2.0），去协程化（线程 + 锁）。
 */
object LocalAdb {
    private const val TAG = "LocalAdb"

    sealed interface LocalAdbState {
        /** API < 30：无线调试不可用。 */
        data object Unsupported : LocalAdbState
        data object NotPaired : LocalAdbState
        data object Off : LocalAdbState
        data object Connecting : LocalAdbState
        data class Ready(val connected: Boolean, val uid: Int?) : LocalAdbState
        data class Unreachable(val issue: Issue, val detail: String) : LocalAdbState

        sealed interface Issue {
            data object WirelessDebuggingOff : Issue
            data object PairingRemoved : Issue
            data class Failed(val message: String) : Issue
        }

        val ready get() = this is Ready && connected
        val label get() = when (this) {
            Unsupported -> "API too old for wireless debugging (need API 30+)"
            NotPaired -> "not paired yet"
            Off -> "wireless debugging is off"
            Connecting -> "connecting"
            is Ready -> if (connected) "ready (uid " + uid + ")" else "ready but not connected"
            is Unreachable -> "unreachable: " + issueLabel(issue)
        }
    }

    private fun issueLabel(i: LocalAdbState.Issue): String = when (i) {
        LocalAdbState.Issue.WirelessDebuggingOff -> "wireless debugging is off"
        LocalAdbState.Issue.PairingRemoved -> "pairing was removed in wireless debugging settings"
        is LocalAdbState.Issue.Failed -> i.message
    }

    private val listeners = CopyOnWriteArrayList<(LocalAdbState) -> Unit>()
    private val lock = ReentrantLock()
    private val pairLock = ReentrantLock()
    private var context: Context? = null
    private var key: AdbKey? = null
    @Volatile private var conn: AdbConnection? = null
    private val inFlight = AtomicInteger(0)
    private val lastTouchMs = AtomicLong(0L)
    @Volatile private var pairingFlow: AdbPairingFlow? = null
    @Volatile private var weEnabledWifi = false

    fun state(): LocalAdbState = stateValue
    fun observe(cb: (LocalAdbState) -> Unit) { listeners += cb; cb(stateValue) }
    private fun setState(s: LocalAdbState) { stateValue = s; for (l in listeners) runCatching { l(s) } }
    @Volatile private var stateValue: LocalAdbState = LocalAdbState.NotPaired

    /** EngineService/MainActivity 启动时调用一次。 */
    fun install(ctx: Context) {
        if (context != null) return
        context = ctx.applicationContext
        stateValue = initialState()
        key = AdbKey.loadOrCreate(File(ctx.noBackupFilesDir, "adb/adbkey"), "DSH@" + Build.MODEL)
        runCatching {
            val filter = IntentFilter().apply {
                addAction(AdbPairingNotifier.ACTION_CODE)
                addAction(AdbPairingNotifier.ACTION_CANCEL)
            }
            ctx.registerReceiver(AdbPairingReceiver(), filter, Context.RECEIVER_NOT_EXPORTED)
        }.onFailure { Log.w(TAG, "pairing receiver registration failed: " + it.message) }
    }

    private fun initialState(): LocalAdbState = when {
        Build.VERSION.SDK_INT < 30 -> LocalAdbState.Unsupported
        !isPaired() -> LocalAdbState.NotPaired
        !enabled() -> LocalAdbState.Off
        else -> LocalAdbState.Ready(connected = false, prefsUid())
    }

    fun describe(): String = state().label + "; secure settings " + (if (canWriteSecureSettings()) "granted" else "not granted")

    fun keyPath(): File? = context?.let { File(it.noBackupFilesDir, "adb/adbkey") }

    fun isPairing(): Boolean = pairingFlow != null

    /** 配对流程状态（FR-SHK-3 UI 轮询用）。 */
    fun pairingFlowState(): AdbPairingFlow? = pairingFlow

    // ---- 配对（FR-SHK-3） ----

    /** 开始配对：mDNS 发现配对端口 → 通知栏输码（10 分钟窗口）。 */
    fun startPairing(): Boolean {
        val ctx = context ?: return false
        if (stateValue is LocalAdbState.Unsupported) return false
        pairLock.lock(); try {
            if (pairingFlow != null) return false
            pairingFlow = AdbPairingFlow(null, busy = true, error = null, errorDetail = null)
            AdbPairingNotifier.showWaiting()
            val portRef = AtomicInteger(0)
            val mdns = AdbMdns(ctx, AdbMdns.TLS_PAIRING) { p ->
                if (p != null && portRef.get() == 0) portRef.set(p)
            }
            mdns.start()
            Thread({
                try {
                    val deadline = System.currentTimeMillis() + PAIRING_WINDOW_MS
                    while (pairingFlow != null && portRef.get() == 0 && System.currentTimeMillis() < deadline) {
                        try { Thread.sleep(200) } catch (_: InterruptedException) { break }
                    }
                    pairLock.lock(); try {
                        val flow = pairingFlow
                        if (flow != null && portRef.get() > 0) {
                            flow.port = portRef.get()
                            AdbPairingNotifier.showCodeEntry(portRef.get())
                        } else if (flow != null) {
                            pairingFlow = null
                            AdbPairingNotifier.showFailed(AdbPairingNotifier.Kind.Off, null)
                        }
                    } finally { pairLock.unlock() }
                } catch (t: Throwable) {
                    Log.w(TAG, "pairing discovery failed", t)
                    pairLock.lock(); try { pairingFlow = null } finally { pairLock.unlock() }
                    AdbPairingNotifier.showFailed(AdbPairingNotifier.Kind.Off, null)
                } finally { mdns.stop() }
            }, "adb-pair-discovery").apply { isDaemon = true; start() }
            setState(LocalAdbState.Connecting)
            return true
        } finally { pairLock.unlock() }
    }

    fun cancelPairing() {
        pairLock.lock(); try { pairingFlow = null } finally { pairLock.unlock() }
        AdbPairingNotifier.cancel()
    }

    /** 通知栏 RemoteInput 回调入口（AdbPairingReceiver 调用）。 */
    fun pair(code: String?, port: Int?) {
        pairLock.lock(); try {
            val flow = pairingFlow
            val p = if (flow != null) (port ?: flow.port) else port
            if (p == null) return
            if (!doPair(code, p)) return
            pairingFlow = null
            AdbPairingNotifier.showDone()
        } finally { pairLock.unlock() }
    }

    private fun doPair(code: String?, port: Int): Boolean {
        val ctx = context ?: return false
        val digits = code?.filter { it.isDigit() }?.take(6).orEmpty()
        if (digits.length != 6) {
            AdbPairingNotifier.showFailed(AdbPairingNotifier.Kind.InvalidCode, port)
            return false
        }
        val k = key ?: return false
        val paired = runCatching {
            AdbPairing(k, this::exportKeyingMaterial).pair(LOCALHOST, port, digits)
            true
        }.getOrElse { t ->
            Log.w(TAG, "pairing failed", t)
            AdbPairingNotifier.showFailed(AdbPairingNotifier.Kind.Failed, port)
            false
        }
        if (!paired) return false
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(P_KEY_PAIRED, true).putBoolean(P_KEY_ENABLED, true).remove(P_KEY_PORT).apply()
        connectToPort(port, userInitiated = true, autoEnable = true)
        return true
    }

    /**
     * RFC 5705 exporter：Conscrypt 的 SSLSocket.exportKeyingMaterial 不在 SDK 接口里（运行时存在），
     * 反射调用；失败抛给 AdbPairing 走 Other 分支。
     */
    private fun exportKeyingMaterial(socket: SSLSocket, label: String, length: Int): ByteArray = try {
        SSLSocket::class.java.methods.first { it.name == "exportKeyingMaterial" }
            .invoke(socket, label, null, length) as ByteArray
    } catch (t: Throwable) {
        throw IOException("exportKeyingMaterial failed: " + t.message, t)
    }

    // ---- 连接（FR-SHK-3） ----

    /** 确保已连接；force=true 忽略当前状态强制重连。返回是否可用。 */
    fun ensureConnected(force: Boolean = false): Boolean {
        val s = stateValue
        if (s is LocalAdbState.Unsupported) return false
        if (!force && s is LocalAdbState.Ready && s.connected) { touch(); return true }
        return connectToPort(null, userInitiated = false, autoEnable = true) != null
    }

    /**
     * 连接流程：手动端口 → 上次端口 → mDNS 发现；都没有则尝试自开无线调试再发现。
     * 返回建立连接的端口；失败返回 null（状态机已更新）。
     */
    private fun connectToPort(manualPort: Int?, userInitiated: Boolean, autoEnable: Boolean): Int? {
        val ctx = context ?: return null
        setState(LocalAdbState.Connecting)
        val candidates = mutableListOf<Int?>()
        if (manualPort != null) candidates.add(manualPort)
        prefsPort()?.let { candidates.add(it) }
        for (p in candidates) {
            if (p != null) openOn(ctx, p)?.let { return it }
        }
        if (!autoEnable) return null
        return if (turnOnWirelessDebuggingAndConnect(ctx)) null else null
    }

    /** 自开无线调试（Settings.Global adb_wifi_enabled）→ mDNS 发现端口 → 连接。成功 true。 */
    private fun turnOnWirelessDebuggingAndConnect(ctx: Context): Boolean {
        if (!canWriteSecureSettings()) {
            setState(LocalAdbState.Unreachable(LocalAdbState.Issue.WirelessDebuggingOff, "WRITE_SECURE_SETTINGS not granted"))
            return false
        }
        if (!Settings.Global.getInt(ctx.contentResolver, ADB_WIFI_ENABLED, 0).let { it == 1 }) {
            runCatching {
                Settings.Global.putInt(ctx.contentResolver, ADB_WIFI_ENABLED, 1)
                weEnabledWifi = true
            }.onFailure { Log.w(TAG, "cannot enable wireless debugging", it) }
        }
        val port = discoverConnectPort(ctx)
        if (port == null) {
            setState(LocalAdbState.Unreachable(LocalAdbState.Issue.WirelessDebuggingOff, "no _adb-tls-connect port found"))
            return false
        }
        return openOn(ctx, port) != null
    }

    /** mDNS 发现 _adb-tls-connect 端口（自开时用更长窗口）。 */
    private fun discoverConnectPort(ctx: Context): Int? {
        val portRef = AtomicInteger(0)
        val mdns = AdbMdns(ctx, AdbMdns.TLS_CONNECT) { p -> if (p != null && portRef.get() == 0) portRef.set(p) }
        mdns.start()
        val waitMs = if (weEnabledWifi) MDNS_WAIT_AFTER_ENABLE_MS else MDNS_WAIT_MS
        val deadline = System.currentTimeMillis() + waitMs
        while (portRef.get() == 0 && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(150) } catch (_: InterruptedException) { break }
        }
        mdns.stop()
        return portRef.get().takeIf { it > 0 }
    }

    /** 打开连接并登记就绪状态。返回端口；失败 null。 */
    private fun openOn(ctx: Context, port: Int): Int? = try {
        val k = key ?: return null
        val c = AdbConnection.open(LOCALHOST, port, k, CONNECT_TIMEOUT_MS.toInt())
        conn = c
        onConnected(ctx, c)
        port
    } catch (t: Throwable) {
        Log.w(TAG, "connect failed on port $port", t)
        conn = null
        setState(failed(t))
        null
    }

    private fun onConnected(ctx: Context, c: AdbConnection) {
        runCatching {
            val id = c.exec("id -u", EXEC_TIMEOUT_MS).code
            val uid = if (id == 0) 0 else id
            selfGrantSecureSettings(ctx)
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(P_KEY_UID, uid).putInt(P_KEY_PORT, c.port).apply()
            setState(LocalAdbState.Ready(connected = true, uid = uid))
            touch()
        }.onFailure { Log.w(TAG, "post-connect setup failed", it) }
    }

    /** 自授 WRITE_SECURE_SETTINGS（无线调试自开/自关需要）。 */
    private fun selfGrantSecureSettings(ctx: Context) {
        runCatching {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(P_KEY_WIFI_ENABLED, weEnabledWifi).apply()
            val out = conn?.exec("pm grant " + ctx.packageName + " android.permission.WRITE_SECURE_SETTINGS", EXEC_TIMEOUT_MS)
            if (out != null && out.code != 0) Log.w(TAG, "pm grant WRITE_SECURE_SETTINGS -> exit " + out.code)
        }.onFailure { Log.w(TAG, "selfGrantSecureSettings failed", it) }
    }

    /** 断开连接；若是我们自开的无线调试则关掉。 */
    fun disconnect() {
        runCatching { conn?.close() }
        conn = null
        if (weEnabledWifi && context?.let { canWriteSecureSettings() } == true) {
            runCatching {
                Settings.Global.putInt(context!!.contentResolver, ADB_WIFI_ENABLED, 0)
            }.onFailure { Log.w(TAG, "cannot disable wireless debugging", it) }
            weEnabledWifi = false
        }
        setState(if (isPaired()) LocalAdbState.Ready(connected = false, prefsUid()) else LocalAdbState.NotPaired)
    }

    // ---- 执行（FR-SHK-4 ADB 通道） ----

    /** 执行命令：自动确保连接，失败重试一次。 */
    fun exec(command: String, timeoutMs: Long = EXEC_TIMEOUT_MS): ShellResult {
        inFlight.incrementAndGet()
        try {
            var attempt = 0
            while (true) {
                val c = conn
                if (c == null) {
                    if (!ensureConnected(force = attempt > 0)) {
                        throw ShellUnavailableException(ShellAccess.state())
                    }
                }
                val result = try {
                    conn!!.exec(command, timeoutMs.coerceAtMost(EXEC_TIMEOUT_MS))
                } catch (e: AdbClosedException) {
                    conn = null
                    if (attempt > 0) throw e
                    attempt++
                    continue
                }
                return result
            }
        } finally {
            touch()
            inFlight.decrementAndGet()
        }
    }

    // ---- FR-CAP-4 display 操作（ADB 通道命令面） ----

    /** am start --display <id>（经 [exec]，自动确保连接）。 */
    fun launchOnDisplay(displayId: Int, component: String? = null, extraArgs: String? = null, timeoutMs: Long = EXEC_TIMEOUT_MS): ShellResult =
        exec(DisplayOps.launchCommand(displayId, component, extraArgs), timeoutMs)

    /** dumpsys display → display id（解析不到 null）。 */
    fun resolveDisplayId(uniqueIdContains: String? = null): Int? {
        val raw = exec(DisplayOps.displayDumpCommand())
        return DisplayOps.parseDisplayId(raw.output, uniqueIdContains)
    }

    /** muting：静音 [pkg]（原模式记入进程内台账；ADB 通道无文件台账，重启即失）。 */
    private val adbMuted = linkedMapOf<String, Pair<String, Int>>()

    fun muteAudio(pkg: String, user: Int = 0): ShellResult {
        val r = exec(DisplayOps.muteCommand(pkg, user))
        if (r.code == 0) adbMuted[pkg] = MuteLedger.parseMode(currentMode(pkg)) to user
        return r
    }

    fun unmuteAudio(pkg: String, user: Int = 0): ShellResult {
        val mode = (adbMuted[pkg]?.first ?: "allow")
        val r = exec(DisplayOps.unmuteCommand(pkg, user, mode))
        if (r.code == 0) adbMuted.remove(pkg)
        return r
    }

    fun releaseDisplay(pkg: String): ShellResult = exec(DisplayOps.stopCommand(pkg))

    fun mutedPackages(): List<String> = adbMuted.keys.toList()

    fun restoreAudio(): ShellResult {
        val pkgs = mutedPackages()
        if (pkgs.isEmpty()) return ShellResult(0, "", VIA_ADB)
        val results = pkgs.map { unmuteAudio(it) }
        return ShellResult(results.maxOf { it.code }, results.joinToString("NL") { it.output }, VIA_ADB)
    }

    private fun currentMode(pkg: String): String =
        exec("appops get --user 0 $pkg PLAY_AUDIO").output

    /** 刷新空闲计时；空闲且没有在途命令时 3 分钟自动断开。 */
    private fun touch() {
        lastTouchMs.set(System.currentTimeMillis())
        scheduleIdleClose()
    }

    private fun scheduleIdleClose() {
        if (idleCloseRunning.compareAndSet(false, true)) {
            Thread({ idleCloseLoop() }, "adb-idle-close").apply { isDaemon = true; start() }
        }
    }
    private fun idleCloseLoop() {
        try {
            while (true) {
                val idle = System.currentTimeMillis() - lastTouchMs.get()
                if (idle >= IDLE_MS && inFlight.get() == 0 && conn != null) {
                    Log.i(TAG, "idle $IDLE_MS ms -> disconnect")
                    disconnect()
                    return
                }
                if (conn == null) return
                try { Thread.sleep(10_000) } catch (_: InterruptedException) { return }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "idle close watcher failed", t)
        }
    }

    private val idleCloseRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    // ---- prefs / 权限 ----

    private fun prefs() = context!!.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun isPaired() = prefs().getBoolean(P_KEY_PAIRED, false)
    private fun enabled() = prefs().getBoolean(P_KEY_ENABLED, false)
    private fun prefsPort() = prefs().getInt(P_KEY_PORT, 0).takeIf { it > 0 }
    private fun prefsUid() = prefs().getInt(P_KEY_UID, -1).takeIf { it >= 0 }
    private fun canWriteSecureSettings() = context?.let {
        runCatching { Settings.System.canWrite(it) }.getOrDefault(false)
    } ?: false

    fun onResume() {
        // install() 由 EngineService 调用；首启 onResume 先于服务创建，context 尚未注入
        // （真机 NPE 实证 2026-12-26）——未装时直接跳过。
        if (context == null) return
        if (isPaired() && stateValue !is LocalAdbState.Ready) ensureConnected()
    }

    const val VIA_ADB = "ADB"
    private const val LOCALHOST = "127.0.0.1"
    private const val PREFS = "local_adb"
    private const val P_KEY_PAIRED = "paired"
    private const val P_KEY_ENABLED = "enabled"
    private const val P_KEY_PORT = "port"
    private const val P_KEY_UID = "uid"
    private const val P_KEY_WIFI_ENABLED = "we_enabled_wifi"
    private const val ADB_WIFI_ENABLED = "adb_wifi_enabled"
    private const val RETRY_AFTER_MS = 20_000L
    private const val IDLE_MS = 3 * 60_000L
    private const val MDNS_WAIT_MS = 4_000L
    private const val MDNS_WAIT_AFTER_ENABLE_MS = 8_000L
    private const val PAIRING_WINDOW_MS = 10 * 60_000L
    private const val CONNECT_TIMEOUT_MS = 10_000L
    private const val EXEC_TIMEOUT_MS = 10_000L

    /** 连接失败 → 状态机映射（纯函数，可测）。 */
    fun failed(e: Throwable): LocalAdbState.Unreachable = when (e) {
        is AdbNotPairedException -> unreachable(LocalAdbState.Issue.PairingRemoved, "pairing was removed in wireless debugging settings")
        is NoPortException, is ConnectException -> unreachable(LocalAdbState.Issue.WirelessDebuggingOff, e.message ?: "connection refused")
            else -> unreachable(LocalAdbState.Issue.Failed(e.message ?: "unknown error"), e.message ?: "unknown error")
    }

    private fun unreachable(issue: LocalAdbState.Issue, detail: String) = LocalAdbState.Unreachable(issue, detail)
}

/** FR-SHK-3 配对流程快照（shizuku_status / UI 轮询用）。 */
data class AdbPairingFlow(
    var port: Int? = null,
    val busy: Boolean = true,
    val error: String? = null,
    val errorDetail: String? = null,
)
