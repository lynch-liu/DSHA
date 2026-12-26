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

    /** exec："exitCode\\noutput" → ShellResult(via=Shizuku)。 */
    fun exec(command: String, timeoutMs: Long): ShellResult {
        val raw = service().exec(command, timeoutMs)
        val nl = raw.indexOf('\n')
        val code = if (nl < 0) raw.trim().toIntOrNull() ?: -1 else raw.substring(0, nl).trim().toIntOrNull() ?: -1
        val output = if (nl < 0) raw.trim() else raw.substring(nl + 1)
        return ShellResult(code, output, VIA_SHIZUKU)
    }

    fun reset() { service = null }
}
