package com.dsh.shell

import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * FR-SHK-4 · shell 执行身份：仅 DSH 自身（经 Shizuku user-service 绑定）能取得。
 * runShell = /system/bin/sh -c（玩具箱 ash），超时杀进程。移植自 DSH-Android
 * core/platform/ShellIdentity.kt（Apache-2.0）。
 */
object ShellIdentity {
    private const val TAG = "ShellIdentity"

    @Volatile private var held = false
    fun acquire() { held = true }
    fun release() { held = false }
    fun get(): ShellIdentity? = if (held) this else null

    /** "exitCode\\noutput"。 */
    fun runShell(command: String, timeoutMs: Long): String {
        val pb = ProcessBuilder("/system/bin/sh", "-c", command)
        pb.redirectErrorStream(true)
        return try {
            val p = pb.start()
            val out = StringBuilder()
            val reader = BufferedReader(InputStreamReader(p.inputStream))
            var line: String?
            while (reader.readLine().also { line = it } != null) out.append(line).append('\n')
            val finished = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                p.destroyForcibly()
                return "-1\\ntimed out after " + timeoutMs + "ms"
            }
            p.exitValue().toString() + "\n" + out.toString().trim()
        } catch (t: Throwable) {
            Log.w(TAG, "runShell failed: " + command, t)
            "-1\n" + t.message
        }
    }
}