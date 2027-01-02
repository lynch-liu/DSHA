package com.dsh.shell

import android.util.Log
import android.content.Context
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
 *   capability/invoke -> ToolResult {ok, content[]}：tools-p1 的 6 条普通权限工具已转真
 *     （file_read / file_list / file_write 见 CapabilityFileTools.kt；
 *      device_status / setting_get / clipboard_get 见 CapabilityTools.kt）；
 *     其余 8 条返回 ok:false + code:"not_implemented"（tools-p2），不再是无条件 ok:true。
 *   capability/changed/budget/update -> 通知透传
 *
 * socketpair 由 EngineService 创建：appFd 留在此，engineFd 经 JNI 以 DSH_BRIDGE_FD 交给进程内引擎。
 * 协议与 t30 真机 VERIFY 矩阵同源（native-matrix.js 用 numeric fd；进程内托管直接传 fd）。
 */
object CapabilityHub {
    private const val TAG = "CapabilityHub"

    // FR-CAP-3 (ENGINE-CONTRACT §3.1 timeout/cancel semantics):
    //  rule 1: ToolDescriptor.timeoutMs is the single source; the engine sends it in
    //          capability/invoke and the hub derives every budget from it.
    //  rule 2: the app answers first — each call runs with a deadline of timeoutMs - 5s;
    //          on expiry the hub cancels the job and answers itself, so the engine never
    //          waits for its own bridge timeout for an app-side call.
    //  rule 3: acting re-check — every side-effecting tool re-checks the call right before
    //          it acts (CallContext.ensureActive), so a call cancelled while it waited
    //          never starts acting (stale taps / replies / launches / writes are impossible).
    //  rule 4: capability/cancel {sessionId, callId, reason} cancels that call's job
    //          (keyed sessionId+callId); cancelling an unknown/finished call is a no-op;
    //          sent as a request it is answered {ok:true}.
    //  rule 5: engine loss — detach() cancels every in-flight bridge call, cancelSession(id)
    //          cancels one session (EngineService calls detach when the bridge EOFs).
    private val registry = CallRegistry()

    /**
     * T104 14 条工具（proposed 口径，待 M1 验收责任人签认）。条数、组、risk、needsUnlock、
     * timeoutMs 与 capability-manifest.json 逐条对齐（清单权威 docs/T104-tools-14.md）：t77 起
     * 14 条 inputSchema 全部写实；注册面不变，免得工具清单漂移打断 prompt 缓存。
     *
     * schema 里刻意不写 required：参数缺失由实现回 bad_args（单一口径在 CapabilityFileTools /
     * CapabilityTools），避免引擎侧 JSON Schema 校验与壳侧校验两套说法。
     */
    private val descriptors = listOf(
        descriptor(
            "file_read", "files", "read",
            "Read a text file inside the shell file sandbox on the phone; relative paths resolve against "
                + "that sandbox root. Returns numbered lines.",
            false, 30_000,
            schema(
                string("path", "File inside the sandbox, e.g. notes/todo.txt"),
                integer("offset", "1-based first line to read (default 1)"),
                integer("limit", "Maximum lines to return (default 2000, cap 20000)"),
            ),
        ),
        descriptor(
            "file_list", "files", "read",
            "List files and directories inside the shell file sandbox on the phone (directories first, "
                + "name-ordered).",
            false, 30_000,
            schema(
                string("path", "Directory inside the sandbox; empty or \".\" means the sandbox root"),
                integer("limit", "Maximum entries to return (default 300, cap 2000)"),
            ),
        ),
        descriptor(
            "file_write", "files", "write",
            "Write UTF-8 text to a file inside the shell file sandbox on the phone, creating parent "
                + "directories. Reads the file back and reports its sha256.",
            false, 30_000,
            schema(
                string("path", "File inside the sandbox, e.g. notes/todo.txt"),
                string("content", "Text to write (UTF-8, cap 4 MiB)"),
                boolean("append", "Append instead of overwrite (default false)"),
                boolean("mkdir", "Create missing parent directories (default true)"),
            ),
        ),
        descriptor(
            "screen_read", "screen", "read",
            "Dump the focused window accessibility tree as indented lines (class, viewId, text, bounds). "
                + "Needs the DSHA accessibility service enabled.",
            false, 30_000,
            schema(
                integer("maxNodes", "Maximum nodes to dump (default 300, cap 2000)"),
            ),
        ),
        descriptor(
            "screen_tap", "screen", "write",
            "Tap a coordinate through the accessibility gesture dispatcher. Needs the DSHA "
                + "accessibility service enabled.",
            true, 60_000,
            schema(
                integer("x", "Tap x coordinate in pixels"),
                integer("y", "Tap y coordinate in pixels"),
            ),
        ),
        descriptor(
            "device_status", "system", "read",
            "Report device status as JSON: build and SDK level, battery level/status/plugged/temperature/voltage, "
                + "power state, network transports, storage and memory figures.",
            false, 15_000, schema(),
        ),
        descriptor(
            "setting_get", "system", "read",
            "Read one Android system setting and report its raw value plus the parsed number when applicable.",
            false, 15_000,
            schema(
                string("key", "Setting key, e.g. font_scale, screen_off_timeout, adb_enabled"),
                string("namespace", "Which table to read: system (default), secure or global"),
            ),
        ),
        descriptor(
            "notification_list", "notifications", "sensitive",
            "List active notifications as key/pkg/title/body lines. Needs the DSHA notification "
                + "listener enabled.",
            false, 30_000,
            schema(
                integer("limit", "Maximum notifications to return (default 50, cap 200)"),
                string("package", "Only notifications from this package (optional)"),
            ),
        ),
        descriptor(
            "notification_dismiss", "notifications", "write",
            "Dismiss one active notification by the key notification_list reported.",
            false, 30_000,
            schema(
                string("key", "Notification key, as reported by notification_list"),
            ),
        ),
        descriptor(
            "notification_reply", "notifications", "dangerous",
            "Reply to a direct-reply action of one notification.",
            false, 60_000,
            schema(
                string("key", "Notification key, as reported by notification_list"),
                string("text", "Reply text"),
            ),
        ),
        descriptor(
            "app_list", "apps", "read",
            "List installed packages with version and system flags, name-ordered by package.",
            false, 30_000,
            schema(
                integer("limit", "Maximum packages to return (default 100, cap 500)"),
            ),
        ),
        descriptor(
            "app_launch", "apps", "write",
            "Launch the launchable activity of a package.",
            true, 60_000,
            schema(
                string("package", "Package name to launch, e.g. com.android.settings"),
            ),
        ),
        descriptor(
            "contacts_search", "comms", "sensitive",
            "Search contacts whose display name contains a substring. Needs READ_CONTACTS granted at "
                + "runtime.",
            false, 30_000,
            schema(
                string("query", "Substring to match in display names"),
                integer("limit", "Maximum contacts to return (default 50, cap 200)"),
            ),
        ),
        descriptor(
            "clipboard_get", "clipboard", "sensitive",
            "Read the clipboard: first item text plus length, sha256, mime types and label. Android 10+ only "
                + "lets the app with input focus read it, so run this while the shell window is in the foreground.",
            false, 15_000,
            schema(integer("maxChars", "Maximum characters of clipboard text to return (default 4000, cap 20000)")),
        ),
        descriptor(
            "adb_shell", "shell", "write",
            "Run a shell command through the unified DeviceShell entry (Shizuku first, self-connected ADB " +
                "otherwise); the result carries a via= label. When neither channel is ready the call " +
                "returns shizuku_not_ready so the Shizuku card can be shown.",
            true, 30_000,
            schema(
                string("command", "Shell command to execute"),
                integer("timeoutMs", "Timeout in ms (default 30000, cap 120000)"),
            ),
        ),
        descriptor(
            "shizuku_status", "shell", "read",
            "Current state of the Shizuku and self-connected ADB channels plus the installer state.",
            false, 10_000,
            schema(),
        ),
        descriptor(
            "shizuku_install", "shell", "write",
            "One-tap install of the bundled official Shizuku APK (PackageInstaller with build-time hash + " +
                "signature verification).",
            false, 15_000,
            schema(),
        ),
        descriptor(
            "adb_pair", "shell", "write",
            "Start wireless-debugging pairing: mDNS discovers the pairing port, the 6-digit code is entered " +
                "via the notification (RemoteInput). Requires Android 11+.",
            false, 15_000,
            schema(),
        ),
    )

    private fun descriptor(
        name: String, group: String, risk: String, description: String,
        needsUnlock: Boolean, timeoutMs: Int, inputSchema: JSONObject,
    ): JSONObject = JSONObject().apply {
            put("name", name)
            put("group", group)
            put("description", description)
            put("inputSchema", inputSchema)
            put("risk", risk)
            put("needsUnlock", needsUnlock)
            put("timeoutMs", timeoutMs)
        }

    /** 只放标准 JSON Schema 关键字（type/properties/description），plugin-device 的 normalizeDescriptor 要求 type=object。 */
    private fun schema(vararg fields: Pair<String, JSONObject>): JSONObject {
        val properties = JSONObject()
        fields.forEach { properties.put(it.first, it.second) }
        return JSONObject().put("type", "object").put("properties", properties)
    }

    private fun field(type: String, description: String): JSONObject =
        JSONObject().put("type", type).put("description", description)

    private fun string(name: String, description: String): Pair<String, JSONObject> = name to field("string", description)
    private fun integer(name: String, description: String): Pair<String, JSONObject> = name to field("integer", description)
    private fun boolean(name: String, description: String): Pair<String, JSONObject> = name to field("boolean", description)

    /**
     * 启动 app 端 JSON-RPC 循环（appFd 与引擎的 socketpair 对端）。
     *
     * t7 起需要 Context：文件沙箱根（getExternalFilesDir）、Settings/Clipboard/BatteryManager
     * 都挂在 Context 上。传 application 级别即可，bridge 线程自己跑，不落主线程。
     */
    /** 已注册能力名集合（自动化规则 Steps 白名单校验口径）。 */
    fun toolNames(): Set<String> = descriptors.map { it.optString("name") }.toSet()

    fun start(appFd: FileDescriptor, context: Context) {
        val appContext = context.applicationContext
        Thread({
            try {
                val reader = BufferedReader(InputStreamReader(FileInputStream(appFd), Charsets.UTF_8))
                val out = FileOutputStream(appFd)
                while (true) {
                    val line = reader.readLine() ?: break
                    val text = line.trim()
                    if (text.isEmpty()) continue
                    Log.i(TAG, "bridge <- $text")
                    val reply = dispatch(text, appContext) ?: continue
                    out.write((reply + "\n").toByteArray(Charsets.UTF_8))
                    out.flush()
                    Log.i(TAG, "bridge -> $reply")
                }
            } catch (e: Exception) {
                Log.i(TAG, "bridge closed: ${e.message}")
            } finally {
                // FR-CAP-3 rule 5: the engine is gone — cancel everything in flight.
                detach()
            }
        }, "capability-hub").apply { isDaemon = true; start() }
    }

    private fun dispatch(line: String, context: Context): String? {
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
                val callId = params.optString("callId", "-")
                val sessionId = params.optString("sessionId", "")
                // FR-CAP-3 rule 1: timeoutMs is the single source — the engine sends the
                // descriptor value; fall back to the descriptor when it omits it.
                val timeoutMs = params.optLong("timeoutMs", descriptorTimeoutMs(tool))
                // 真实现：派发到 CapabilityTools；失败回 ok:false + error.code，插件侧转成工具报错。
                val job = registry.begin(sessionId, callId, tool, timeoutMs) { call ->
                    CapabilityTools.dispatch(context, tool, args, call)
                }
                // Rule 2: the app answers first — deadline = timeoutMs - 5s.
                val budgetMs = registry.budgetOf(timeoutMs)
                if (!job.await(budgetMs)) {
                    job.cancel("deadline " + budgetMs + "ms expired before the call finished")
                    Log.w(TAG, "invoke " + tool + " callId=" + callId + " deadline " + budgetMs + "ms expired")
                    respond(id, toolResult(CapabilityFileTools.Outcome.err("timeout", "call exceeded its budget of " + budgetMs + "ms before answering")))
                } else {
                    val outcome = job.outcome() ?: CapabilityFileTools.Outcome.err("internal_error", "call produced no outcome")
                    Log.i(TAG, "invoke " + tool + " callId=" + callId + " ok=" + outcome.ok +
                        (outcome.code?.let { " code=" + it } ?: ""))
                    respond(id, toolResult(outcome))
                }
            }
            "capability/cancel" -> {
                // FR-CAP-3 rule 4: cancel that call's job (keyed sessionId+callId);
                // unknown/finished = no-op; as a request it is answered {ok:true}.
                val params = msg.optJSONObject("params") ?: JSONObject()
                val callId = params.optString("callId", "")
                val sessionId = params.optString("sessionId", "")
                val cancelled = registry.cancel(callId, sessionId.ifEmpty { null })
                Log.i(TAG, "bridge cancel callId=" + callId + " session=" + sessionId + " reason=" + params.optString("reason") + " cancelled=" + cancelled.size)
                respond(id, JSONObject().put("ok", true))
            }
            else -> {
                Log.i(TAG, "bridge notification: $method")
                // 有 id 的请求必须回话，否则插件要等到 timeoutMs 才失败（plugin-device/index.js:218）。
                if (id == null) null else errorReply(id, -32601, "method not found: $method")
            }
        }
    }

    /** ToolResult：{ok, content[]}；失败时补 error{code,message}（ENGINE-CONTRACT §3 口径）。 */
    private fun toolResult(outcome: CapabilityFileTools.Outcome): JSONObject = JSONObject().apply {
        put("ok", outcome.ok)
        put("content", JSONArray().put(JSONObject().put("type", "text").put("text", outcome.text)))
        // FR-CAP-4：后台屏失败原因平铺到 ToolResult 顶层（lastDisplayError，PRD 6.2），
        // 模型可见性由 content 文本承载（plugin-device 只透传 content）。
        outcome.lastDisplayError?.takeIf { it.isNotBlank() }?.let { put("lastDisplayError", it) }
        if (!outcome.ok) {
            val firstLine = outcome.text.lineSequence().firstOrNull()?.take(300) ?: "the device capability failed"
            put("error", JSONObject().put("code", outcome.code ?: "failed").put("message", firstLine))
        }
    }

    private fun respond(id: Int?, result: JSONObject): String =
        if (id == null) result.toString()
        else JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString()

    private fun errorReply(id: Int, code: Int, message: String): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("error", JSONObject().put("code", code).put("message", message)).toString()

    /** Fallback budget when the engine omits timeoutMs (rule 1: the descriptor is the single source). */
    private fun descriptorTimeoutMs(tool: String): Long =
        descriptors.firstOrNull { it.optString("name") == tool }?.optLong("timeoutMs", DEFAULT_TIMEOUT_MS) ?: DEFAULT_TIMEOUT_MS

    /** FR-CAP-3 rule 5: engine loss — cancel every in-flight bridge call. Called when the bridge EOFs. */
    fun detach() {
        val n = registry.cancelAll("engine stopped").size
        if (n > 0) Log.i(TAG, "detach: cancelled " + n + " in-flight bridge call(s)")
    }

    /** FR-CAP-3 rule 5: cancel every call of one session. */
    fun cancelSession(sessionId: String) {
        val n = registry.cancelSession(sessionId).size
        if (n > 0) Log.i(TAG, "cancelSession " + sessionId + ": cancelled " + n + " bridge call(s)")
    }

    private const val DEFAULT_TIMEOUT_MS = 30_000L

    /** 建 socketpair：返回 [appFd, engineFd]。 */
    fun makeSocketPair(): Array<FileDescriptor> {
        val appFd = FileDescriptor()
        val engineFd = FileDescriptor()
        Os.socketpair(OsConstants.AF_UNIX, OsConstants.SOCK_STREAM, 0, appFd, engineFd)
        return arrayOf(appFd, engineFd)
    }
}
