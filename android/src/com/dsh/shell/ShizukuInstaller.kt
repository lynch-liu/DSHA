package com.dsh.shell

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** FR-SHK-1 (PRD 6.6) · 内置官方 Shizuku APK 的一键安装：assets/shizuku/shizuku.apk
 * 经 PackageInstaller 会话安装（同签名可覆盖更新）。安装前做 hash + 签名校验。
 * 移植自 DSH-Android core/platform/ShizukuInstaller.kt（Apache-2.0），去协程化。
 */
object ShizukuInstaller {
    private const val TAG = "ShizukuInstaller"

    sealed interface ShizukuInstallState {
        data object Idle : ShizukuInstallState
        /** 已跳转「安装未知应用」设置；用户回来允许后自动续装。 */
        data object AwaitingUnknownSources : ShizukuInstallState
        data object UnknownSourcesDenied : ShizukuInstallState
        /** 写会话 / 等系统确认框 / 安装中。 */
        data object Installing : ShizukuInstallState
        data object Cancelled : ShizukuInstallState
        data class Failed(val status: Int, val message: String?) : ShizukuInstallState

        val busy get() = this == Installing
        val label get() = when (this) {
            Idle -> "idle"
            AwaitingUnknownSources -> "awaiting unknown-sources permission"
            UnknownSourcesDenied -> "unknown-sources denied"
            Installing -> "installing"
            Cancelled -> "cancelled"
            is Failed -> "failed ($status)" + (message?.let { ": $it" } ?: "")
        }
    }

    @Volatile private var stateValue: ShizukuInstallState = ShizukuInstallState.Idle
    fun state(): ShizukuInstallState = stateValue
    private fun setState(s: ShizukuInstallState) { stateValue = s }

    private val receiverRegistered = AtomicBoolean(false)
    private val host = arrayOfNulls<Activity>(1)
    private var awaitingSince = 0L

    /** 内置 APK（构建时由 build.ps1 放入 assets/shizuku/）。 */
    val bundled: Boolean get() = runCatching {
        AppContext.get()?.assets?.list("shizuku")?.contains(ASSET_NAME) == true
    }.getOrDefault(false)

    /** 已装 Shizuku 的 versionCode，未装为 null。 */
    fun installedVersionCode(): Long? = runCatching {
        val ctx = AppContext.get() ?: return null
        val pi = ctx.packageManager.getPackageInfo(ShellAccess.PACKAGE, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    }.getOrNull()

    /** 已装版本低于内置 APK（可覆盖更新）。 */
    val updateAvailable: Boolean get() = bundled && (installedVersionCode() ?: Long.MAX_VALUE) < SHIZUKU_VERSION_CODE

    /** 能力工具入口：发起安装（FR-SHK-1 一键安装）。 */
    fun install(activity: Activity?) {
        if (activity != null) host[0] = activity
        ensureReceiver()
        if (stateValue.busy || !bundled) return
        val ctx = AppContext.get() ?: return
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            awaitingSince = System.currentTimeMillis()
            setState(ShizukuInstallState.AwaitingUnknownSources)
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
            if (runCatching { ctx.startActivity(settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure) {
                awaitingSince = 0L
                setState(ShizukuInstallState.Failed(PackageInstaller.STATUS_FAILURE_BLOCKED, null))
            }
            return
        }
        startSession()
    }

    /** 回到前台时调用：从「安装未知应用」设置页回来后自动续装（FR-SHK-1）。 */
    fun resumeAfterSettings() {
        if (stateValue != ShizukuInstallState.AwaitingUnknownSources || awaitingSince == 0L) return
        if (System.currentTimeMillis() - awaitingSince > RESUME_WINDOW_MS) {
            awaitingSince = 0L
            setState(ShizukuInstallState.Idle)
            return
        }
        awaitingSince = 0L
        val ctx = AppContext.get() ?: return
        if (ctx.packageManager.canRequestPackageInstalls()) startSession()
        else setState(ShizukuInstallState.UnknownSourcesDenied)
    }

    fun reset() {
        if (!stateValue.busy && stateValue != ShizukuInstallState.AwaitingUnknownSources) setState(ShizukuInstallState.Idle)
    }

    private fun ensureReceiver() {
        if (!receiverRegistered.compareAndSet(false, true)) return
        val ctx = AppContext.get() ?: return
        runCatching {
            ctx.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) = onStatus(i)
            }, IntentFilter(ACTION_STATUS), Context.RECEIVER_NOT_EXPORTED)
        }.onFailure { Log.w(TAG, "status receiver register failed", it) }
    }

    private fun startSession() {
        setState(ShizukuInstallState.Installing)
        Thread({
            val result = runCatching { writeAndCommit() }
            result.exceptionOrNull()?.let {
                Log.w(TAG, "install session failed", it)
                setState(ShizukuInstallState.Failed(PackageInstaller.STATUS_FAILURE, it.message))
            }
        }, "shizuku-install").apply { isDaemon = true; start() }
    }

    /** 资产流直灌会话；先做 hash + 签名双校验（PRD：build-time hash+signature check）。 */
    private fun writeAndCommit() {
        val ctx = AppContext.get() ?: throw IllegalStateException("no context")
        if (!verifyBundled(ctx)) throw SecurityException("bundled Shizuku APK failed hash/signature verification")
        val installer = ctx.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ShellAccess.PACKAGE)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            if (Build.VERSION.SDK_INT >= 33) setPackageSource(PackageInstaller.PACKAGE_SOURCE_OTHER)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                ctx.assets.open(ASSET_PATH).use { input ->
                    session.openWrite("shizuku.apk", 0, -1).use { out -> input.copyTo(out, 1 shl 16); session.fsync(out) }
                }
                val status = Intent(ACTION_STATUS).setPackage(ctx.packageName)
                session.commit(PendingIntent.getBroadcast(ctx, id, status, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
            }
        } catch (t: Throwable) {
            runCatching { installer.abandonSession(id) }
            throw t
        }
    }

    /** SHA-256(资产) == 构建期记录 + 归档签名证书 SHA-256 == 构建期记录。 */
    private fun verifyBundled(ctx: Context): Boolean = runCatching {
        val tmp = File(ctx.cacheDir, "shizuku.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        ctx.assets.open(ASSET_PATH).use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                    out.write(buf, 0, n)
                }
            }
        }
        if (digest.digest().toHex() != SHIZUKU_APK_SHA256) return false
        val info = ctx.packageManager.getPackageArchiveInfo(tmp.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES) ?: return false
        val certs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        val sha = certs?.firstOrNull()?.toByteArray()?.sha256Hex()
        sha == SHIZUKU_CERT_SHA256
    }.getOrDefault(false)

    private fun ByteArray.toHex(): String = buildString(size * 2) { for (b in this) append("0123456789abcdef".substring(b.toInt() ushr 4, (b.toInt() ushr 4) + 1)).append("0123456789abcdef".substring(b.toInt() and 0x0F, (b.toInt() and 0x0F) + 1)) }
    private fun ByteArray.sha256Hex(): String = MessageDigest.getInstance("SHA-256").digest(this).toHex()

    private fun onStatus(i: Intent) {
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i(TAG, "status $status ${message.orEmpty()}")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm == null) { setState(ShizukuInstallState.Failed(status, message)); return }
                val a = host[0]?.takeUnless { it.isFinishing || it.isDestroyed }
                val ok = if (a != null) runCatching { a.startActivity(confirm) }.isSuccess
                else runCatching { AppContext.get()?.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                if (!ok) setState(ShizukuInstallState.Failed(status, message))
            }
            PackageInstaller.STATUS_SUCCESS -> { setState(ShizukuInstallState.Idle); ShellAccess.refresh() }
            PackageInstaller.STATUS_FAILURE_ABORTED -> setState(ShizukuInstallState.Cancelled)
            else -> setState(ShizukuInstallState.Failed(status, message))
        }
    }

    fun describe(): String = "shizuku install: " + stateValue.label +
        "; bundled=" + bundled + "; updateAvailable=" + updateAvailable +
        "; installed=" + (installedVersionCode() != null)

    private const val ASSET_NAME = "shizuku.apk"
    private const val ASSET_PATH = "shizuku/$ASSET_NAME"
    private const val ACTION_STATUS = "com.dsh.shell.SHIZUKU_INSTALL_STATUS"
    private const val RESUME_WINDOW_MS = 10 * 60_000L
    const val SHIZUKU_VERSION_CODE = 1_086_265_083L
    const val SHIZUKU_VERSION_NAME = "13.6.0.r1086.2650830c"
    const val SHIZUKU_APK_SHA256 = "6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f"
    const val SHIZUKU_CERT_SHA256 = "268b5590e868fb08bae7e0ac413564cd1ff88f5ccff74af9dbd0dc918e30db30"
}
