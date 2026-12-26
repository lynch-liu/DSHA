package com.dsh.shell

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import rikka.shizuku.Shizuku
import com.dsh.aidl.IShellService
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * FR-SHK-4 · Shizuku 通道：bind user-service（exec + fs），就绪判定走 ShellAccess。
 * 移植自 DSH-Android core/platform/ShizukuShell.kt（Apache-2.0），去协程化。
 */
object ShizukuShell {
    private const val TAG = "ShizukuShell"
    private const val BIND_TIMEOUT_MS = 30_000L

    @Volatile private var service: IShellService? = null
    private val main = Handler(Looper.getMainLooper())
    fun ready(): Boolean = ShellAccess.state().ready

    fun service(): IShellService {
        service?.let { if (it.asBinder().pingBinder()) return it }
        val s = ShellAccess.state()
        if (!s.ready) throw ShellUnavailableException(s)
        return bind()
    }

    private fun bind(): IShellService {
        val ctx = AppContext.get()?.applicationContext ?: throw ShellUnavailableException(ShellAccess.state())
        val args = Shizuku.UserServiceArgs(ComponentName(ctx, ShellUserService::class.java))
            .daemon(false).processNameSuffix("shell").debuggable(false).version(1)
        val latch = CountDownLatch(1)
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (binder != null && binder.pingBinder()) { service = IShellService.Stub.asInterface(binder); latch.countDown() }
            }
            override fun onServiceDisconnected(name: ComponentName?) { service = null }
        }
        main.post { runCatching { Shizuku.bindUserService(args, connection) } }
        if (!latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            // 启动慢/残留绑定：解绑，下次调用从头绑定。
            runCatching { Shizuku.unbindUserService(args, connection, true) }
            throw ShellUnavailableException(ShellAccess.state())
        }
        return service ?: throw ShellUnavailableException(ShellAccess.state())
    }

    /** exec："exitCode\noutput" → ShellResult(via=Shizuku)（解析走 [parseExecResult]）。 */
    fun exec(command: String, timeoutMs: Long = 10_000L): ShellResult =
        parseExecResult(service().exec(command, timeoutMs), VIA_SHIZUKU)

    // ---- FR-CAP-4 display 操作（后台屏命令面；全部经 exec 以 uid 2000 执行） ----

    private val muted by lazy {
        MuteLedger(File(AppContext.get()?.filesDir ?: File("/data/local/tmp"), DisplayOps.MUTE_LEDGER_NAME))
    }

    /** am start --display <id>：把活动启动到指定屏（0=用户屏，M2b 虚拟屏 id 由解析取得）。 */
    fun launchOnDisplay(displayId: Int, component: String? = null, extraArgs: String? = null, timeoutMs: Long = 10_000): ShellResult =
        exec(DisplayOps.launchCommand(displayId, component, extraArgs), timeoutMs)

    /** dumpsys display → display id（uniqueId 命中；解析不到 null，调用方降级）。 */
    fun resolveDisplayId(uniqueIdContains: String? = null): Int? {
        val raw = service().exec(DisplayOps.displayDumpCommand(), 10_000)
        return DisplayOps.parseDisplayId(parseExecResult(raw).output, uniqueIdContains)
    }

    /** muting：静音 [pkg]（PLAY_AUDIO ignore；原模式记入台账）。 */
    fun muteAudio(pkg: String, user: Int = 0): ShellResult {
        val r = exec(DisplayOps.muteCommand(pkg, user))
        if (r.code == 0) muted.put(pkg, MuteLedger.parseMode(currentMode(pkg)), user)
        return r
    }

    /** 取消 muting：恢复台账里的原模式（无记录按 allow）。 */
    fun unmuteAudio(pkg: String, user: Int = 0): ShellResult {
        val entry = muted.get(pkg)
        val mode = if (entry != null) MuteLedger.restoreMode(entry.first) else "allow"
        val r = exec(DisplayOps.unmuteCommand(pkg, user, mode))
        if (r.code == 0) muted.remove(pkg)
        return r
    }

    /** 释放：停掉 [pkg] 在后台屏上的活动。 */
    fun releaseDisplay(pkg: String): ShellResult = exec(DisplayOps.stopCommand(pkg))

    /** 台账里还静音着的 App（进程重启后恢复用）。 */
    fun mutedPackages(): List<String> = muted.packages()

    /** 还声音：逐条恢复台账（app_launch 收尾/服务销毁时调用）。 */
    fun restoreAudio(): ShellResult {
        val pkgs = mutedPackages()
        if (pkgs.isEmpty()) return ShellResult(0, "", VIA_SHIZUKU)
        val results = pkgs.map { unmuteAudio(it) }
        return ShellResult(results.maxOf { it.code }, results.joinToString("\n") { it.output }, VIA_SHIZUKU)
    }

    private fun currentMode(pkg: String): String =
        parseExecResult(service().exec("appops get --user 0 $pkg PLAY_AUDIO", 10_000)).output

    fun reset() { service = null }
}