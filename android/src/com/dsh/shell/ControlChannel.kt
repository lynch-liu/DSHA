package com.dsh.shell

import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * T103 控制副通道：读引擎 stdout 的换行分隔 JSON（ENGINE-CONTRACT §1：android 方法）。
 *
 * android/host/listen {port, protocol, entryUrl} -> EngineManager 拿签名入口 URL 喂 WebView。
 * android/host/ready / 最小事件集（turn 起止、待审批、等待用户）按 T105 落地，此处先透传日志。
 *
 * t70：引擎 stdout（native 侧 dup2 到管道，含 stderr）逐行 tee 到 logcat
 * （tag DSH-ENGINE）与可选的 dsh-home 日志文件，使 api-gateway/remote-access
 * 等运行期激活错误在 logcat 可见（此前引擎输出只以 "control:" 前缀混在
 * ControlChannel tag 里，激活错误行不可检索）。
 */
object ControlChannel {
    private const val TAG = "ControlChannel"

    /** t70：tee 目标（dsh-home/engine-stdout.log）；null 时只打 logcat。 */
    @Volatile
    var teeLogFile: File? = null
        private set

    private var logWriter: OutputStreamWriter? = null

    fun setTeeLogFile(file: File?) {
        teeLogFile = file
        if (file != null) {
            file.parentFile?.mkdirs()
            logWriter = OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8)
        }
    }

    fun start(fd: FileDescriptor, onListen: (port: Int, protocol: String, entryUrl: String) -> Unit) {
        Thread({
            try {
                BufferedReader(InputStreamReader(FileInputStream(fd), Charsets.UTF_8)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val text = line!!.trim()
                        if (text.isEmpty()) continue
                        Log.i(TAG, "control: $text")
                        Log.i("DSH-ENGINE", text)
                        tee(text)
                        handle(text, onListen)
                    }
                }
            } catch (e: Exception) {
                Log.i(TAG, "control channel closed: ${e.message}")
            }
        }, "control-channel").apply { isDaemon = true; start() }
    }

    private fun tee(text: String) {
        val w = logWriter ?: return
        try {
            w.write(text)
            w.write("\n")
            w.flush()
        } catch (_: Exception) {
            // 日志落盘失败不影响控制通道
        }
    }

    private fun handle(line: String, onListen: (Int, String, String) -> Unit) {
        val msg = runCatching { org.json.JSONObject(line) }.getOrNull()
        if (msg != null) {
            val method = msg.optString("method")
            when (method) {
                "android/host/listen" -> {
                    val port = msg.optJSONObject("params")?.optInt("port", -1) ?: -1
                    val protocol = msg.optJSONObject("params")?.optString("protocol", "http") ?: "http"
                    val entryUrl = msg.optJSONObject("params")?.optString("entryUrl", "") ?: ""
                    Log.i(TAG, "android/host/listen port=$port protocol=$protocol entryUrl=$entryUrl")
                    if (port > 0 && entryUrl.isNotEmpty()) onListen(port, protocol, entryUrl)
                }
                else -> Log.i(TAG, "control notification: $method")
            }
            return
        }
        // t29 兜底：当前引擎载荷的 web-app 以 printUrl 口径把入口 URL 打在 stdout
        // （"dsh web: http://127.0.0.1:PORT/?token=..."），android/host/listen JSON
        // 由能力桥（t30）落地前，先从该行解析端口与 entryUrl 喂 WebView。
        val m = Regex("dsh web: (https?://[^\\s]+)").matchEntire(line)
        if (m != null) {
            val url = m.groupValues[1]
            val port = runCatching {
                java.net.URI(url).port
            }.getOrDefault(-1)
            Log.i(TAG, "fallback listen from stdout: port=$port entryUrl=$url")
            if (port > 0) onListen(port, if (url.startsWith("https")) "https" else "http", url)
        }
    }
}
