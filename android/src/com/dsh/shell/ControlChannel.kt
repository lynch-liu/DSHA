package com.dsh.shell

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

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

    // ---- 壳 UI 2.0：GET/PUT /app-notes 端点（filesDir/app-notes.json）----
    // 引擎 webserver 之外由壳进程自持的回环 HTTP：web-app（引擎 WebView，CSP
    // connect-src 放行 http://127.0.0.1:*）可直接 fetch http://127.0.0.1:<port>/app-notes，
    // 无需改 engine.zip。安全口径：只绑 127.0.0.1（不出回环）；token 与引擎入口 URL
    // 同源（android/host/listen 捕获），GET/PUT 都带 ?token=；token 未捕获（引擎未起）
    // 一律 503 —— fail-closed，绝不在无门禁下读写记忆。
    private const val APP_NOTES_PATH = "/app-notes"
    /** t70：单条合并写端点（信封契约；body {id,pkg,text,kind}）。 */
    private const val APP_NOTES_ITEM_PATH = "/app-notes/item"
    private const val APP_NOTES_PORT = 48731

    /** 实际监听端口（固定端口被占时退回随机回环端口）。 */
    @Volatile
    private var appNotesPort = 0

    /** 宿主 Context（用于响应 android/host/open_file 拉起内置配置查看器）。 */
    @Volatile
    private var hostContext: Context? = null

    /** 与引擎入口 URL 同源的 token；null = 引擎尚未 listen（端点 503）。 */
    @Volatile
    private var appNotesToken: String? = null

    /** 诊断/UI 用：端点完整地址（token 未捕获前为 null）。 */
    fun appNotesEndpoint(): String? =
        appNotesToken?.let { "http://127.0.0.1:$appNotesPort$APP_NOTES_PATH?token=$it" }

    fun start(appNotesContext: Context? = null, fd: FileDescriptor, onListen: (port: Int, protocol: String, entryUrl: String) -> Unit) {
        if (appNotesContext != null) {
            hostContext = appNotesContext.applicationContext
            startAppNotesServer(appNotesContext)
        }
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
                    captureAppNotesToken(entryUrl)
                    if (port > 0 && entryUrl.isNotEmpty()) onListen(port, protocol, entryUrl)
                }
                "android/host/open_file" -> {
                    val filePath = msg.optJSONObject("params")?.optString("path", "")?.trim().orEmpty()
                    val ctx = hostContext
                    if (filePath.isNotEmpty() && ctx != null) {
                        runCatching {
                            val intent = android.content.Intent(ctx, ConfigViewerActivity::class.java)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                .putExtra(ConfigViewerActivity.EXTRA_FILE_PATH, filePath)
                            ctx.startActivity(intent)
                        }.onFailure { e ->
                            Log.e(TAG, "open_file failed for $filePath: ${e.message}")
                        }
                    } else {
                        Log.w(TAG, "open_file ignored: path='$filePath' ctx=${ctx != null}")
                    }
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
            captureAppNotesToken(url)
            if (port > 0) onListen(port, if (url.startsWith("https")) "https" else "http", url)
        }
    }

    /** 从入口 URL 解析 token 武装 /app-notes 端点门禁（同源 token）。 */
    private fun captureAppNotesToken(entryUrl: String) {
        if (entryUrl.isEmpty()) return
        val token = runCatching { Uri.parse(entryUrl).getQueryParameter("token") }.getOrNull()
        if (!token.isNullOrEmpty() && token != appNotesToken) {
            appNotesToken = token
            Log.i(TAG, "app-notes endpoint armed with engine token")
        }
    }

    // ---- /app-notes HTTP 服务（回环、token 门禁，见 start() 注释）----

    private fun startAppNotesServer(context: Context) {
        Thread({
            val server = runCatching {
                ServerSocket(APP_NOTES_PORT, 0, InetAddress.getByName("127.0.0.1"))
            }.getOrElse {
                // 固定端口被占（罕见）：退回随机回环端口，地址仅 logcat 可发现。
                ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))
            }
            appNotesPort = server.localPort
            Log.i(TAG, "app-notes endpoint listening: GET/PUT $APP_NOTES_PATH (+ PUT $APP_NOTES_ITEM_PATH) at http://127.0.0.1:$appNotesPort (loopback only, token-gated)")
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                try {
                    client.soTimeout = 10_000
                    handleAppNotesRequest(client, context)
                } catch (e: Exception) {
                    Log.w(TAG, "app-notes request failed: ${e.message}")
                    runCatching { writeResponse(client, 500, "text/plain", "internal error") }
                } finally {
                    runCatching { client.close() }
                }
            }
        }, "app-notes-http").apply { isDaemon = true; start() }
    }

    private fun handleAppNotesRequest(client: Socket, context: Context) {
        val input = client.getInputStream()
        val requestLine = readLine(input)
        if (requestLine.isNullOrBlank()) {
            writeResponse(client, 400, "text/plain", "bad request")
            return
        }
        val parts = requestLine.split(' ')
        if (parts.size < 2) {
            writeResponse(client, 400, "text/plain", "bad request")
            return
        }
        val method = parts[0].uppercase()
        val rawPath = parts[1]
        val path = Uri.parse(rawPath).path
        // t70：路由分两支——/app-notes（web 旧契约）与 /app-notes/item（单条合并写）。
        if (path != APP_NOTES_PATH && path != APP_NOTES_ITEM_PATH) {
            writeResponse(client, 404, "text/plain", "not found")
            return
        }
        // token 门禁：未捕获（引擎未起）→ 503；带了但不对 → 401。
        val token = appNotesToken
        if (token == null) {
            writeResponse(client, 503, "application/json", """{"error":"engine not up yet"}""")
            return
        }
        val queryToken = Uri.parse(rawPath).getQueryParameter("token").orEmpty()
        if (queryToken != token) {
            writeResponse(client, 401, "application/json", """{"error":"bad token"}""")
            return
        }
        when (method) {
            "GET" -> {
                // 信封 + 旧格式镜像（pkg→{note,updatedAt}），旧 web-app 读法不破。
                val notes = AppNotesStore.envelopeJson(context)
                writeResponse(client, 200, "application/json; charset=utf-8", notes.toString())
            }
            "PUT" -> {
                val length = readHeaders(input).getOrDefault("content-length", "0").toIntOrNull() ?: 0
                val body = readBody(input, length)
                if (path == APP_NOTES_ITEM_PATH) {
                    handleItemPut(client, context, body)
                } else {
                    handleMapPut(client, context, body)
                }
            }
            else -> writeResponse(client, 405, "application/json", """{"error":"method not allowed"}""")
        }
    }

    /** PUT /app-notes/item：body {id,pkg,text,kind} → 单条合并（只动定位 id+pkg 的条目）。 */
    private fun handleItemPut(client: Socket, context: Context, body: String) {
        val root = runCatching { org.json.JSONObject(body) }.getOrNull()
        if (root == null) {
            writeResponse(client, 400, "application/json; charset=utf-8", """{"error":"body is not valid JSON"}""")
            return
        }
        val id = root.optString("id", "")
        if (id.isEmpty()) {
            writeResponse(client, 400, "application/json; charset=utf-8", """{"error":"body is missing the id field"}""")
            return
        }
        val pkg = root.optString("pkg", "")
        if (pkg.isEmpty()) {
            writeResponse(client, 400, "application/json; charset=utf-8", """{"error":"body is missing the pkg field"}""")
            return
        }
        val text = root.optString("text", "")
        val kind = root.optString("kind", AppNotesStore.KIND_ENTRY)
        val item = AppNotesStore.NoteItem(id, pkg, text, kind, null)
        when (val r = AppNotesStore.putItem(context, item)) {
            is AppNotesStore.PutOutcome.Saved -> writeResponse(
                client, 200, "application/json; charset=utf-8",
                """{"ok":true,"id":""" + jsonEscape(r.note.id) + "}",
            )
            is AppNotesStore.PutOutcome.Duplicate -> writeResponse(
                client, 400, "application/json; charset=utf-8",
                """{"error":"duplicate of ${r.note.id}: ${jsonEscape(r.note.text)}"}""",
            )
            is AppNotesStore.PutOutcome.Rejected -> writeResponse(
                client, 400, "application/json; charset=utf-8",
                """{"error":""" + jsonEscape(r.message) + "}",
            )
            is AppNotesStore.PutOutcome.NotFound -> writeResponse(
                client, 404, "application/json; charset=utf-8",
                """{"error":"no note $id"}""",
            )
        }
    }

    /** PUT /app-notes（web 旧契约）：逐 pkg upsert 合并，绝不整文件重写。 */
    private fun handleMapPut(client: Socket, context: Context, body: String) {
        val bad = AppNotesStore.putNoteMap(context, body)
        if (bad == null) {
            writeResponse(client, 200, "application/json; charset=utf-8", """{"ok":true}""")
        } else {
            writeResponse(
                client, 400, "application/json; charset=utf-8",
                """{"error":""" + jsonEscape(bad) + "}",
            )
        }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().removeSuffix("\r")
            sb.append(b.toChar())
        }
    }

    private fun readHeaders(input: InputStream): Map<String, String> {
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: return headers
            if (line.isEmpty()) return headers
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
    }

    private fun readBody(input: InputStream, length: Int): String {
        if (length <= 0) return ""
        val buf = ByteArray(length)
        var off = 0
        while (off < length) {
            val n = input.read(buf, off, length - off)
            if (n == -1) break
            off += n
        }
        return String(buf, 0, off, Charsets.UTF_8)
    }

    private fun writeResponse(client: Socket, status: Int, contentType: String, body: String) {
        client.getOutputStream().use { out ->
            val bytes = body.toByteArray(Charsets.UTF_8)
            out.write("HTTP/1.1 $status ${statusText(status)}\r\n".toByteArray())
            out.write("Content-Type: $contentType\r\n".toByteArray())
            out.write("Content-Length: ${bytes.size}\r\n".toByteArray())
            out.write("Connection: close\r\n".toByteArray())
            out.write("\r\n".toByteArray())
            out.write(bytes)
            out.flush()
        }
    }

    private fun statusText(status: Int): String = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        500 -> "Internal Server Error"
        503 -> "Service Unavailable"
        else -> "Status $status"
    }

    private fun jsonEscape(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
    }
}
