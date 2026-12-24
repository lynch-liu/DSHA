package com.dsh.shell

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.widget.LinearLayout
import android.widget.TextView

/**
 * T107/T110：WebView 壳（工程壳层，非 web-app 前端）。
 *
 * 引擎地址唯一来源 = ControlChannel 从引擎 stdout 解析的 android/host/listen；
 * 引擎不可达或超时按 T110/T111 口径走指数退避重试与失败文案：
 *   - 连接超时（45s 无 listen）→ 状态栏文案 + 2s/4s/8s/16s 退避重启服务（最多 5 次）；
 *   - 5 次仍无 listen → 「引擎不可用，点按重试」终态文案（T110 连接失败文案）；
 *   - ensure() 失败沿用「引擎装载失败」文案。
 * 成功收到 listen 后清零计数，加载 WebView（首次 loadUrl 触发 web-app 首屏）。
 * 视图全部代码构建（无 res/layout，dev 冒烟口径）。
 */
class MainActivity : Activity() {
    companion object {
        private const val TAG = "ShellActivity"
        private const val ACTION_START = "com.dsh.shell.START"
        private const val LISTEN_TIMEOUT_MS = 45_000L
        private const val MAX_START_ATTEMPTS = 5
        private const val BASE_BACKOFF_MS = 2_000L
    }

    private lateinit var webView: WebView
    private lateinit var status: TextView
    private val handler = Handler(Looper.getMainLooper())

    private var engineUrl: String? = null
    private var engineStartArmed = false
    private var startAttempts = 0
    private var listenTimeout: Runnable? = null

    private val listenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != EngineService.ACTION_LISTEN) return
            engineUrl = intent.getStringExtra(EngineService.EXTRA_ENTRY_URL)
            listenTimeout?.let { handler.removeCallbacks(it) }
            listenTimeout = null
            startAttempts = 0
            Log.i(TAG, "engine listening: $engineUrl")
            status.text = "engine ready"
            status.setTextColor(0xFF138A4A.toInt())
            loadEngine(engineUrl)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(0xFFB0B0B0.toInt())
            setPadding(16, 16, 16, 16)
            text = "starting engine…"
        }
        webView = WebView(this).apply {
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            // t33 根因（设备实测）：脚本元素从未执行（内联/外部均不跑，eval/fetch 正常）
            // ——javaScriptEnabled 未显式开启。显式打开，data: URL 探针证实修复口径。
            settings.javaScriptEnabled = true
            // t67 修复（G5，t63 实测）：WebView 默认 domStorage 关闭 → localStorage=null
            // （opaque origin），SPA snapshot store rehydration 失败约 15 条非致命 console
            // 错误。显式开启 DOM 存储，loopback http origin 下 localStorage 可用。
            settings.domStorageEnabled = true
        }
        root.addView(status)
        // t77 根因（12-24 19:04 真机 dumpsys 实证）：无 LayoutParams 的 addView 让 LinearLayout
        // 默认 WRAP_CONTENT×WRAP_CONTENT，WebView 对 wrap_content 高度测得 0 →
        // `WebView{... 0,86-1440,86}`（h=0），SPA 实际在跑但一个像素不画 = 黑屏。
        // 637cbe8（M1-ACCEPT）用 addContentView(MATCH_PARENT, MATCH_PARENT) 时正常显示，
        // ea207cb(t32) 改成 LinearLayout 时丢了参数。修复：宽度满幅、高度 weight=1 吃掉剩余空间。
        root.addView(
            webView,
            android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        setContentView(root)
        // t33：dev/local 构建口径开启 WebView CDP 调试（真机验证 plugin bundle 加载）。
        WebView.setWebContentsDebuggingEnabled(true)
        // t33：WebView 侧 CSP 放行 loopback 多源（壳层可控，dev/local 构建口径）。
        // t32 补跑 BLOCKED 根因：plugin bundle 以多源 URL（localhost/127.0.0.1/多端口）
        // 加载，不满足 WebView 侧 script-src，SPA 未挂载、14 工具注册不可验证。
        // 引擎响应头 csp=null、SPA 静态 index 无 CSP meta——壳层在主文档响应注入
        // permissive CSP meta：script-src/connect-src 放行 loopback 多源。
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                if (!request.isForMainFrame) return super.shouldInterceptRequest(view, request)
                Log.i(TAG, "CSP intercept: main-frame ${request.url}")
                // 1) 先走 super（命中缓存/已缓冲响应时直接拿到 body）
                var body: String? = null
                var contentType: String? = null
                var resp: WebResourceResponse? = super.shouldInterceptRequest(view, request)
                if (resp != null) {
                    body = resp.data?.use { it.bufferedReader().use { r -> r.readText() } }
                    contentType = resp.responseHeaders?.get("Content-Type")
                }
                // 2) super 返回 null（WebView 自行发请求——token URL 主文档即此路径）：
                //    自取 URL，patch 后回造响应，否则 CSP 注入永远落不了地。
                //    引擎 token 流：GET /?token=.. → 303 + Set-Cookie → ./（需带 Cookie），
                //    HttpURLConnection 不带 cookie store，须手动两步（t33 设备实测）。
                if (body.isNullOrEmpty() && resp == null) {
                    var fetched = false
                    for (attempt in 1..3) {
                        try {
                            val base = java.net.URL(request.url.toString())
                            var conn = base.openConnection() as java.net.HttpURLConnection
                            conn.connectTimeout = 5000
                            conn.readTimeout = 10_000
                            conn.instanceFollowRedirects = false
                            conn.setRequestProperty("Accept", "text/html,application/xhtml+xml")
                            val code = conn.responseCode
                            var finalCode = code
                            if (code in 300..399) {
                                val cookie = conn.getHeaderField("Set-Cookie")?.substringBefore(';')
                                val location = conn.getHeaderField("Location") ?: "./"
                                conn.disconnect()
                                // 拦截回造响应会短路 WebView 原生 303 流——auth cookie 须手动
                                // 注入 CookieManager，否则后续同源子资源 401。
                                if (cookie != null) {
                                    android.webkit.CookieManager.getInstance().setCookie(base.toString(), cookie)
                                    android.webkit.CookieManager.getInstance().flush()
                                }
                                val resolved = java.net.URL(base, location).toString()
                                conn = java.net.URL(resolved).openConnection() as java.net.HttpURLConnection
                                conn.connectTimeout = 5000
                                conn.readTimeout = 10_000
                                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml")
                                if (cookie != null) conn.setRequestProperty("Cookie", cookie)
                                finalCode = conn.responseCode
                            }
                            contentType = conn.contentType
                            body = if (finalCode in 200..299) {
                                conn.inputStream.bufferedReader().use { it.readText() }
                            } else {
                                conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                            }
                            conn.disconnect()
                            fetched = body.isNotEmpty()
                            if (fetched) break
                        } catch (e: Exception) {
                            Log.w(TAG, "CSP self-fetch attempt $attempt failed: ${e.javaClass.simpleName}: ${e.message}")
                        }
                        if (attempt < 3) Thread.sleep(500L)
                    }
                    if (!fetched) return super.shouldInterceptRequest(view, request)
                }
                if (body.isNullOrEmpty()) {
                    Log.i(TAG, "CSP intercept: empty body for ${request.url}")
                    return resp
                }
                // t64 修复：directive 值与 meta 包装分离——诊断（t63）发现 content 属性尾
                // `ws://localhost:*">` 字面量导致 meta directive 解析错误 + connect-src
                // 非法源；同时原实现把整段 `<meta ...>` 字面量塞进 Content-Security-Policy
                // 响应头（应只放 directive 值），双策略解析互相污染。拆开构造：
                //   cspDirectives = 纯 directive 列表（header 与 meta 共用同一份合法值）
                //   csp          = 包好的 meta 标签（只进 HTML body）
                val cspDirectives = "default-src 'self' http://127.0.0.1:* http://localhost:* 'unsafe-inline' 'unsafe-eval'; " +
                    "script-src 'self' 'unsafe-inline' 'unsafe-eval' http://127.0.0.1:* http://localhost:*; " +
                    "connect-src 'self' http://127.0.0.1:* http://localhost:* ws://127.0.0.1:* ws://localhost:* wss://127.0.0.1:* wss://localhost:*"
                val csp = "<meta http-equiv=\"Content-Security-Policy\" content=\"$cspDirectives\">";
                val patched = if (body.contains("</head>")) {
                    "${body.substring(0, body.indexOf("</head>"))}$csp</head>${body.substring(body.indexOf("</head>") + 7)}"
                } else body
                if (patched == body) {
                    Log.i(TAG, "CSP intercept: no </head> marker for ${request.url}")
                    return resp
                }
                Log.i(TAG, "CSP meta injected into main document (${patched.length} B)")
                return WebResourceResponse(
                    "text/html",
                    "utf-8",
                    200,
                    "OK",
                    java.util.HashMap<String, String>().apply {
                        put("Content-Type", contentType ?: "text/html")
                        // t64：header 只放 directive 值（与 meta 同源同值），不放 `<meta ...>` 包装字面量
                        put("Content-Security-Policy", cspDirectives)
                    },
                    patched.byteInputStream(),
                )
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                Log.i(TAG, "console ${consoleMessage.messageLevel()}: ${consoleMessage.message()}")
                return true
            }
        }
        registerReceiver(listenReceiver, IntentFilter(EngineService.ACTION_LISTEN))
    }

    override fun onResume() {
        super.onResume()
        maybeStartService()
    }

    /** 单次装载周期只武装一次；退避重试走 handler 自己循环。 */
    private fun maybeStartService() {
        if (engineStartArmed || engineUrl != null) return
        engineStartArmed = true
        startEngineService()
    }

    private fun startEngineService() {
        try {
            startService(Intent(this, EngineService::class.java).setAction(ACTION_START))
        } catch (e: Exception) {
            // Android 12+：activity 后台化（keyguard/recents）时启动普通服务会被系统拒——
            // 不能让进程崩，退避重试等窗口焦点回来再启（t32 设备实测 FATAL 根因）。
            Log.w(TAG, "service start deferred: ${e.message}")
            armListenTimeout()
            return
        }
        armListenTimeout()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && engineUrl == null && !engineStartArmed) maybeStartService()
    }

    /** T111 口径：listen 不达即退避重启；终态留给 T110 失败文案。 */
    private fun armListenTimeout() {
        listenTimeout?.let { handler.removeCallbacks(it) }
        val timeout = object : Runnable {
            override fun run() {
                if (engineUrl != null) return
                startAttempts++
                if (startAttempts >= MAX_START_ATTEMPTS) {
                    Log.e(TAG, "engine never listened after $MAX_START_ATTEMPTS attempts")
                    status.text = "DSH engine unavailable — tap screen to retry"
                    status.setTextColor(0xFFC62828.toInt())
                    engineStartArmed = false // 允许用户点按后重新武装
                    return
                }
                val delay = minOf(BASE_BACKOFF_MS * (1L shl (startAttempts - 1)), 30_000L)
                status.text = "engine not responding — retry in ${delay / 1000}s (attempt $startAttempts/$MAX_START_ATTEMPTS)"
                status.setTextColor(0xFFB26A00.toInt())
                Log.w(TAG, "no entryUrl in ${LISTEN_TIMEOUT_MS}ms; retry $startAttempts/$MAX_START_ATTEMPTS in ${delay}ms")
                handler.postDelayed({ startEngineService() }, delay)
            }
        }
        listenTimeout = timeout
        handler.postDelayed(timeout, LISTEN_TIMEOUT_MS)
    }

    private fun loadEngine(url: String?) {
        if (url == null) {
            status.text = "engine produced no entryUrl"
            return
        }
        webView.loadUrl(url)
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(listenReceiver)
    }
}
