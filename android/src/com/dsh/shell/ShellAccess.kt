package com.dsh.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import rikka.shizuku.Shizuku
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * FR-SHK (PRD 6.6) · Shizuku 通道状态的唯一事实源：Shizuku 的 binder received/dead 与
 * permission-result 回调、Shizuku 包增删广播驱动，不轮询。移植自 DSH-Android
 * core/platform/ShellAccess.kt（Apache-2.0），去协程/Hilt 化：状态用 AtomicReference +
 * 观察者列表，refresh() 由 MainActivity.onResume 与回调触发。
 */
object ShellAccess {
    private const val TAG = "ShellAccess"

    /** Shizuku 通道现状。 */
    sealed interface ShellState {
        /** Shizuku 未安装。 */
        data object NotInstalled : ShellState
        /** 已安装但 server 未跑（重启后典型）。[wasReady]：之前在这里就绪过。 */
        data class InstalledNotRunning(val wasReady: Boolean) : ShellState
        /** server 在跑、DSH 未授权。 */
        data class RunningNoPermission(val denied: Boolean) : ShellState
        data object Ready : ShellState
        /** server 太老（user services 需要 v11+）。 */
        data class Unsupported(val version: Int) : ShellState

        val ready get() = this == Ready
        val reason get() = when (this) {
            NotInstalled -> "Shizuku is not installed"
            is InstalledNotRunning -> "Shizuku is installed but not running" + if (wasReady) " (it stops after a reboot)" else ""
            is RunningNoPermission -> "DSH is not authorized in Shizuku"
            Ready -> "Shizuku is ready"
            is Unsupported -> "the installed Shizuku is too old (API $version)"
        }
        val hint get() = when (this) {
            NotInstalled -> "install Shizuku from DSH -> Settings -> Phone permissions (optional)"
            is InstalledNotRunning -> if (wasReady) "open Shizuku and tap Start (needed again after every reboot)"
                else "turn on Wireless debugging in Developer options, then pair and start it in Shizuku"
            is RunningNoPermission -> if (denied) "denied before: enable DSH under Authorized apps in Shizuku" else "tap Authorize in DSH (Shizuku shows its prompt)"
            Ready -> "nothing to do"
            is Unsupported -> "update Shizuku to the latest version, then start it again"
        }
    }

    /** 一次探针结果；[classify] 把它映射成 [ShellState]（纯函数，可测）。 */
    data class ShellProbe(
        val binderAlive: Boolean,
        val serverVersion: Int?,
        val granted: Boolean?,
        val denied: Boolean,
        val managerInstalled: Boolean,
        val wasReady: Boolean,
    )

    private val listeners = CopyOnWriteArrayList<(ShellState) -> Unit>()
    @Volatile private var current: ShellState = ShellState.NotInstalled
    private val prefs: Context? = null
    private val declined = ConcurrentHashMap.newKeySet<String>()

    fun state(): ShellState = current
    fun observe(cb: (ShellState) -> Unit) { listeners += cb; cb(current) }
    fun removeObserver(cb: (ShellState) -> Unit) { listeners.remove(cb) }

    private var context: Context? = null

    /** MainActivity/EngineService 启动时调用一次：注册 Shizuku 回调与包广播。 */
    fun install(ctx: Context) {
        if (context != null) return
        context = ctx.applicationContext
        runCatching {
            Shizuku.addBinderReceivedListenerSticky { refresh() }
            Shizuku.addBinderDeadListener { refresh() }
            Shizuku.addRequestPermissionResultListener { code, _ -> if (code == REQUEST_CODE) refresh() }
        }.onFailure { Log.w(TAG, "Shizuku listener registration failed: " + it.message) }
        val ctx = ctx.applicationContext
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        runCatching {
            ctx.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) { if (i.data?.schemeSpecificPart == PACKAGE) refresh() }
            }, filter, Context.RECEIVER_NOT_EXPORTED)
        }
        refresh()
    }

    /** 立刻重估（cheap：一次 ping、一次权限检查、一次包查询）。 */
    fun refresh(): ShellState {
        val s = classify(probe())
        val ctx = context
        if (s.ready && ctx != null && !ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_WAS_READY, false)) {
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_WAS_READY, true).apply()
        }
        current = s
        for (l in listeners) runCatching { l(s) }
        return s
    }

    private fun probe(): ShellProbe {
        val ctx = context ?: return ShellProbe(false, null, null, false, false, false)
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val version = if (!alive) null else runCatching { if (Shizuku.isPreV11()) 10 else Shizuku.getVersion() }.getOrNull()
        val granted = if (version == null || version < MIN_VERSION) null
            else runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrNull()
        val denied = granted == false && runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
        return ShellProbe(alive, version, granted, denied, managerVersion() != null, wasReadyBefore())
    }

    fun serverVersion(): Int? = if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) null
        else runCatching { if (Shizuku.isPreV11()) 10 else Shizuku.getVersion() }.getOrNull()

    fun describe(s: ShellState = current): String =
        s.reason + "; app " + (managerVersion()?.ifEmpty { "?" } ?: "not installed") +
            "; server API " + (serverVersion() ?: "-") + " (needs $MIN_VERSION+); next: " + s.hint

    private fun wasReadyBefore() = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.getBoolean(KEY_WAS_READY, false) ?: false

    /** 已安装的 Shizuku manager 版本名，未安装为 null。 */
    fun managerVersion(): String? = context?.packageManager?.let { pm ->
        runCatching { pm.getPackageInfo(PACKAGE, 0).versionName ?: "" }.getOrNull()
    }

    /** Shizuku 自己的授权弹窗（server 未跑时为 no-op）。 */
    fun requestPermission() {
        if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    // ---- per-session 跳过（FR-SHK-5 卡片「不用了」） ----
    fun decline(sessionId: String) { if (sessionId.isNotEmpty()) declined += sessionId }
    fun isDeclined(sessionId: String) = sessionId in declined

    // ---- FR-SHK-2：开机启动（无线调试）提示 ----
    /** Shizuku 13.6+/Android 11+ 可经无线调试开机自启（无 root）。 */
    val bootTipApplicable: Boolean get() = Build.VERSION.SDK_INT >= 30 && managerVersion()?.let { atLeast(it, 13, 6) } == true
    val bootTipDismissed: Boolean get() = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.getBoolean(KEY_BOOT_TIP, false) ?: false
    fun dismissBootTip() = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()?.putBoolean(KEY_BOOT_TIP, true)?.apply()

    // ---- intents ----
    fun launchIntent(): Intent? = context?.packageManager?.getLaunchIntentForPackage(PACKAGE)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** 有 Google Play 时返回商店页，否则 null（调用方用浏览器开 RELEASES_URL）。 */
    fun playStoreIntent(): Intent? {
        val ctx = context ?: return null
        val hasPlay = runCatching { ctx.packageManager.getPackageInfo("com.android.vending", 0); true }.getOrDefault(false)
        if (!hasPlay) return null
        return Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE")).setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun developerOptionsIntent(): Intent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun classify(p: ShellProbe): ShellState {
            if (p.binderAlive && p.serverVersion != null) {
                if (p.serverVersion < MIN_VERSION) return ShellState.Unsupported(p.serverVersion)
                when (p.granted) {
                    true -> return ShellState.Ready
                    false -> return ShellState.RunningNoPermission(p.denied)
                    null -> {}
                }
            }
            return if (p.managerInstalled) ShellState.InstalledNotRunning(p.wasReady) else ShellState.NotInstalled
    }

    const val PACKAGE = "moe.shizuku.privileged.api"
    const val RELEASES_URL = "https://github.com/RikkaApps/Shizuku/releases/latest"
    const val REQUEST_CODE = 7
    const val MIN_VERSION = 11
    private const val PREFS_NAME = "shell_access"
    private const val KEY_WAS_READY = "was_ready"
    private const val KEY_BOOT_TIP = "boot_tip_dismissed"

    /** "13.6.0.r1086.2650830c" >= major.minor ? */
    fun atLeast(versionName: String, major: Int, minor: Int): Boolean {
            val p = versionName.split('.', '-', ' ').mapNotNull { it.toIntOrNull() }
            val ma = p.getOrNull(0) ?: return false
            return ma > major || (ma == major && (p.getOrNull(1) ?: 0) >= minor)
        }
}
