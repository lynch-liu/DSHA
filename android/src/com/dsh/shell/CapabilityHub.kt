package com.dsh.shell

import android.util.Log
import android.system.Os
import android.system.OsConstants
import java.io.BufferedReader
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import org.json.JSONArray
import org.json.JSONObject

/**
 * T105 能力桥 · dev 冒烟口径（真 CapabilityHub 归 T105；本卡先把注册冒烟跑通）。
 *
 * 与 plugin-device（js/packages/plugin-device）走 newline-delimited JSON-RPC 2.0：
 *   capability/list    -> ToolDescriptor[]（14 条，见 docs/T104-tools-14.md + capability-manifest.json）
 *   capability/invoke -> ToolResult {ok, content[]}（dev stub；真实现 T105/T104）
 *   capability/changed/budget/update -> 通知透传
 *
 * socketpair 由 EngineService 创建：appFd 留在此，engineFd 经 JNI 以 DSH_BRIDGE_FD 交给进程内引擎。
 * 协议与 t30 真机 VERIFY 矩阵同源（native-matrix.js 用 numeric fd；进程内托管直接传 fd）。
 */
object CapabilityHub {
    private const val TAG = "CapabilityHub"

    /** T104 14 条工具（proposed 口径，待 M1 验收责任人签认）。 */
    private val descriptors = listOf(
        descriptor("file_read", "files", "read", "Read a file from the phone storage.", false, 30_000),
        descriptor("file_list", "files", "read", "List files in a directory.", false, 30_000),
        descriptor("file_write", "files", "write", "Write content to a file.", false, 30_000),
        descriptor("screen_read", "screen", "read", "Read the screen (element tree or pixels).", false, 30_000),
        descriptor("screen_tap", "screen", "write", "Tap a coordinate on the screen.", true, 60_000),
        descriptor("device_status", "system", "read", "Report device status (battery, connectivity, ...).", false, 15_000),
        descriptor("setting_get", "system", "read", "Read a system setting value.", false, 15_000),
        descriptor("notification_list", "notifications", "sensitive", "List notifications.", false, 30_000),
        descriptor("notification_dismiss", "notifications", "write", "Dismiss a notification.", false, 30_000),
        descriptor("notification_reply", "notifications", "dangerous", "Reply to a notification.", false, 60_000),
        descriptor("app_list", "apps", "read", "List installed apps.", false, 30_000),
        descriptor("app_launch", "apps", "write", "Launch an app by package name.", true, 60_000),
        descriptor("contacts_search", "comms", "sensitive", "Search contacts.", false, 30_000),
        descriptor("clipboard_get", "clipboard", "sensitive", "Read the clipboard.", false, 15_000),
    )

    private fun descriptor(
        name: String, group: String, risk: String, description: String,
        needsUnlock: Boolean, timeoutMs: Int,
    ): JSONObject = JSONObject().apply {
            put("name", name)
            put("group", group)
            put("description", description)
            put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject()))
            put("risk", risk)
            put("needsUnlock", needsUnlock)
            put("timeoutMs", timeoutMs)
        }

    /** 启动 app 端 JSON-RPC 循环（appFd 与引擎的 socketpair 对端）。 */
    fun start(appFd: FileDescriptor) {
        Thread({
            try {
                val reader = BufferedReader(InputStreamReader(FileInputStream(appFd), Charsets.UTF_8))
                val out = FileOutputStream(appFd)
                while (true) {
                    val line = reader.readLine() ?: break
                    val text = line.trim()
                    if (text.isEmpty()) continue
                    Log.i(TAG, "bridge <- $text")
                    val reply = dispatch(text) ?: continue
                    out.write((reply + "\n").toByteArray(Charsets.UTF_8))
                    out.flush()
                    Log.i(TAG, "bridge -> $reply")
                }
            } catch (e: Exception) {
                Log.i(TAG, "bridge closed: ${e.message}")
            }
        }, "capability-hub").apply { isDaemon = true; start() }
    }

    private fun dispatch(line: String): String? {
        val msg = runCatching { JSONObject(line) }.getOrNull() ?: return null
        val id = if (msg.has("id")) msg.getInt("id") else null
        val method = msg.optString("method")
        return when (method) {
            "capability/list" -> {
                val tools = JSONArray()
                descriptors.forEach { tools.put(it) }
                respond(id, JSONObject().put("tools", tools))
            }
            "capability/invoke" -> {
                val params = msg.optJSONObject("params") ?: JSONObject()
                val tool = params.optString("tool", "?")
                val args = params.optJSONObject("args")
                val body = "[dev stub] tool=$tool args=${args?.toString().orEmpty()}"
                respond(id, JSONObject().apply {
                    put("ok", true)
                    put("content", JSONArray().put(JSONObject().put("type", "text").put("text", body)))
                })
            }
            else -> {
                Log.i(TAG, "bridge notification: $method")
                null // 通知无应答
            }
        }
    }

    private fun respond(id: Int?, result: JSONObject): String =
        if (id == null) result.toString()
        else JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString()

    /** 建 socketpair：返回 [appFd, engineFd]。 */
    fun makeSocketPair(): Array<FileDescriptor> {
        val appFd = FileDescriptor()
        val engineFd = FileDescriptor()
        Os.socketpair(OsConstants.AF_UNIX, OsConstants.SOCK_STREAM, 0, appFd, engineFd)
        return arrayOf(appFd, engineFd)
    }
}
