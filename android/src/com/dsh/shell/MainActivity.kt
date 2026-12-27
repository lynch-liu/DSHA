package com.dsh.shell

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Switch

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
 * t73（真机 d25353bb / Android 12 实证）：息屏或锁屏冷启时 Activity 不可见 ⇒ app 处于后台 ⇒
 * AMS 在 startService 即抛 ForegroundServiceStartNotAllowedException（"Background start not
 * allowed … app is in background"），EngineService 根本没被创建。正确口径：不计失败次数、
 * 挂起等 Activity 回到前台（onResume / 窗口焦点）再武装重试；不得烧完 5 次退避进终态。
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
    private lateinit var popupLayer: FrameLayout
    private var authPopup: WebView? = null
    private val handler = Handler(Looper.getMainLooper())

    private var engineUrl: String? = null
    private var engineStartArmed = false
    // t73：AMS 拒 FGS start（息屏/锁屏冷启）时置位——本次启动不算「已武装」，
    // 等 Activity 可见再重试；区别于引擎真超时的退避重试路径。
    private var backgroundStartDeferred = false
    private var startAttempts = 0
    private var listenTimeout: Runnable? = null

    private val listenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val action = intent.action
            val value = if (action == EngineService.ACTION_DIED) {
                intent.getStringExtra(EngineService.EXTRA_LAST_FAILURE)
            } else {
                intent.getStringExtra(EngineService.EXTRA_ENTRY_URL)
            }
            handleServiceEvent(action, value)
        }
    }

    // t80：进程内直连回调（EngineService.notifyUi），与广播兜底汇聚到同一处。
    private val serviceUiObserver: (String, String?) -> Unit = { action, value ->
        handleServiceEvent(action, value)
    }

    private fun handleServiceEvent(action: String?, value: String?) {
        when (action) {
            EngineService.ACTION_LISTEN -> {
                if (value == null || engineUrl == value) return
                engineUrl = value
                listenTimeout?.let { handler.removeCallbacks(it) }
                listenTimeout = null
                startAttempts = 0
                Log.i(TAG, "engine listening: $engineUrl")
                status.text = "engine ready"
                status.setTextColor(0xFF138A4A.toInt())
                loadEngine(engineUrl)
            }
            // m2a-keepalive：RestartPolicy 终态（有界重试耗尽）→ 原因可见 + 一键重启
            EngineService.ACTION_DIED -> {
                val reason = value ?: lastFailureText()
                engineUrl = null
                EngineService.lastEntryUrl = null
                Log.w(TAG, "engine died: $reason")
                status.text = "engine exited: $reason"
                status.setTextColor(0xFFB22222.toInt())
                status.setOnClickListener { restartEngine() }
                status.text = "engine exited: $reason — tap to restart"
            }
        }
    }

    /** m2a-keepalive UI 一键重启：stop+start 重走 maybeStartService 的完整武装路径。 */
    private fun restartEngine() {
        Log.i(TAG, "ui restart requested")
        runCatching { stopService(Intent(this, EngineService::class.java)) }
        startService(Intent(this, EngineService::class.java))
    }

    private fun lastFailureText(): String {
        return runCatching {
            java.io.File(filesDir, "engine-last-failure.txt").readText().trim()
        }.getOrDefault("unknown (no failure record)")
    }

    // ---- m2a-keepalive ReliabilityDoctor（判据⑤：4 类问题状态 + 可执行入口） ----
    private var doctorView: LinearLayout? = null

    private fun showDoctor() {
        if (doctorView == null) {
            doctorView = buildDoctor()
            val root = webView.parent as? android.widget.LinearLayout
            root?.addView(
                doctorView,
                android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ),
            )
        }
        doctorView?.visibility = View.VISIBLE
        webView.visibility = View.GONE
    }

    private fun hideDoctor() {
        doctorView?.visibility = View.GONE
        webView.visibility = View.VISIBLE
    }

    private fun buildDoctor(): LinearLayout {
        val pm = getSystemService(PowerManager::class.java)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF111111.toInt())
            setPadding(16, 16, 16, 16)
        }
        layout.addView(TextView(this).apply {
            text = "ReliabilityDoctor（本 ROM 已验：OnePlus PHK110/HD1913 Android 14；其余 ROM 未验）"
            textSize = 13f
            setTextColor(0xFFB0B0B0.toInt())
        })
        // ① 后台限制：前台服务声明 + t73 挂起-可见重试口径
        layout.addView(doctorRow("① 后台限制", "前台服务已声明 specialUse；息屏冷启走挂起-可见重试（t73）", "打开应用详情") { openAppDetails() })
        // ② 电池优化：可执行入口 = 申请豁免
        val batteryState = if (pm?.isIgnoringBatteryOptimizations(packageName) == true) {
            "已豁免电池优化"
        } else {
            "未豁免（省电模式可能杀引擎）"
        }
        layout.addView(doctorRow("② 电池优化", batteryState, "申请豁免") {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        // ③ 自启：ColorOS 无公开 API，手动入口 + 其余 ROM 未验登记
        layout.addView(doctorRow("③ 自启", "ColorOS 无公开 API，需手动开启（设置→应用→自启动）；其余 ROM 未验", "打开应用详情") { openAppDetails() })
        // ④ 权限：运行时授予状态 + 打开权限页
        layout.addView(doctorRow("④ 权限", doctorPermissionState(), "打开权限页") {
            startActivity(Intent(this, PermissionActivity::class.java))
        })
        // ⑤ D-11 ② 局域网访问：默认关；开启需选 IP + 风险披露 + 重启引擎生效
        val lanState = if (LanAccess.isEnabled(this)) {
            "已开启（${LanAccess.getHost(this)}）"
        } else {
            "未开启（仅本机可访问）"
        }
        layout.addView(doctorRow("⑤ 局域网访问", lanState, "设置") {
            showLanSettingsDialog()
        })
        layout.addView(Button(this).apply {
            text = "返回"
            setOnClickListener { hideDoctor() }
        })
        return layout
    }

    /**
     * D-11 ② 局域网访问设置弹窗：开关（默认关）+ 风险披露 + 自选局域网 IP +
     * 对外 URL（带 token）展示。保存后重启引擎使 --host/--trusted-host 生效。
     */
    private fun showLanSettingsDialog() {
        val ips = LanAccess.enumerateLanIps()
        val view = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
        }
        val switch = Switch(this).apply {
            isChecked = LanAccess.isEnabled(this@MainActivity)
            text = "局域网访问（同 Wi-Fi 的设备可访问本机界面）"
        }
        view.addView(switch)
        view.addView(TextView(this).apply {
            text = "风险披露：开启后同一 Wi-Fi 内的任何设备均可尝试访问；" +
                "请仅在可信网络开启，并妥善保管下面的访问地址（带 token）。"
            textSize = 12f
            setTextColor(0xFFB0B0B0.toInt())
        })
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            if (ips.isEmpty()) listOf("未发现局域网地址") else ips,
        )
        if (ips.isNotEmpty() && LanAccess.getHost(this) !in ips) {
            // 已存 host 不在当前枚举里（Wi-Fi 换网）：保留原值一行备查。
            view.addView(TextView(this).apply {
                text = "已存地址 ${LanAccess.getHost(this@MainActivity)} 不在当前网络枚举内"
                textSize = 12f
                setTextColor(0xFF808080.toInt())
            })
        }
        view.addView(TextView(this).apply { text = "选择本机局域网地址"; textSize = 13f })
        view.addView(spinner)
        val urlHint = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF808080.toInt())
        }
        view.addView(urlHint)
        fun refreshUrl() {
            val host = if (switch.isChecked && ips.isNotEmpty()) ips[spinner.selectedItemPosition] else ""
            val url = if (host.isNotBlank()) LanAccess.lanUrl(engineUrl, host) else null
            urlHint.text = url ?: "（未开启或引擎未就绪；开启保存后重启引擎，URL 将在此显示）"
        }
        switch.setOnCheckedChangeListener { _, _ -> refreshUrl() }
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) = refreshUrl()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        refreshUrl()
        AlertDialog.Builder(this)
            .setTitle("局域网访问（D-11）")
            .setView(view)
            .setPositiveButton("保存并重启引擎") { _, _ ->
                val host = if (switch.isChecked && ips.isNotEmpty()) ips[spinner.selectedItemPosition] else ""
                LanAccess.setEnabled(this, switch.isChecked, host)
                restartEngine()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun doctorRow(title: String, state: String, actionLabel: String, action: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 12, 0, 12)
            addView(TextView(this@MainActivity).apply {
                text = "$title：$state"
                textSize = 13f
                setTextColor(0xFFE0E0E0.toInt())
            })
            addView(Button(this@MainActivity).apply {
                text = actionLabel
                setOnClickListener { action() }
            })
        }
    }

    private fun doctorPermissionState(): String {
        val ids = arrayOf(
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.ACCESS_NOTIFICATION_POLICY",
            "android.permission.WRITE_SETTINGS",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.READ_CONTACTS",
        )
        val granted = ids.count { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        return "运行时权限 $granted/${ids.size} 已授予（缺项可用「打开权限页」补）"
    }

    private fun openAppDetails() {
        val uri = Uri.fromParts("package", packageName, null)
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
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
            // t81：账号登录走 window.open('about:blank') 弹窗（BrowserLogin），需允许多窗口
            // 才会回调 WebChromeClient.onCreateWindow。
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(true)
        }
        root.addView(status)
        // m2a-keepalive 判据⑤：体检入口（4 类问题状态 + 可执行入口）
        val doctorButton = Button(this).apply {
            text = "自检（ReliabilityDoctor）"
            setOnClickListener { showDoctor() }
        }
        root.addView(doctorButton)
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
        // m2a-keepalive：体检容器不在 onCreate 预建空占位（t80 根因：非空占位让
        // showDoctor 的首次构建分支永远不成立）；点「自检」时 showDoctor() 懒构建并挂载。
        // t81：登录弹窗层——子 WebView 覆盖在根布局之上，平时 GONE。
        popupLayer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        setContentView(FrameLayout(this).apply {
            addView(root, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(popupLayer, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        })
        // m2a-keepalive：状态栏点按 = 引擎不在时一键重启
        status.setOnClickListener { if (engineUrl == null) restartEngine() }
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
                // t81：CSP 注入只针对本机引擎页面；外站（OAuth 授权页等）原样交给 WebView，
                // 否则会把只放行 loopback 的 CSP 注入 platform.deepseek.com 把登录页脚本全拦死。
                val reqHost = request.url.host ?: ""
                if (reqHost != "127.0.0.1" && reqHost != "localhost" && reqHost != "::1" && reqHost != "[::1]") {
                    return super.shouldInterceptRequest(view, request)
                }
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

            // t81（真机 19:28 用户实测「点登录没反应」）：dsh-client-ui-settings-account 的
            // BrowserLogin.begin() 先 window.open('about:blank','_blank') 再 popup.location.replace
            // (authorizeUrl)。Android WebView 未实现 onCreateWindow 时 window.open 返回 null，
            // 弹窗从不打开、授权页从未加载（引擎无任何 [deepseek-account] 日志）。接管后弹窗由
            // 子 WebView 承载：授权页 https://platform.deepseek.com → 登录后 302 回
            // http://127.0.0.1:<enginePort>/oauth/callback，由 WebView 网络栈直达引擎完成 PKCE 兑换。
            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                Log.i(TAG, "onCreateWindow isDialog=$isDialog isUserGesture=$isUserGesture")
                closeAuthPopup()
                val popup = WebView(this@MainActivity).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    settings.setSupportMultipleWindows(true)
                    // https 授权页顶层跳回 http loopback 回调：兼容模式避免被当混合内容拦。
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest): Boolean {
                            Log.i(TAG, "popup navigating: ${request.url.host}${request.url.path}")
                            return false
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                            Log.i(TAG, "popup console ${consoleMessage.messageLevel()}: ${consoleMessage.message()}")
                            return true
                        }
                        override fun onCloseWindow(window: WebView?) {
                            Log.i(TAG, "popup onCloseWindow")
                            closeAuthPopup(window)
                        }
                    }
                }
                authPopup = popup
                popupLayer.addView(popup, FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                popupLayer.visibility = View.VISIBLE
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }
        }
        // API 33+（t77/API37 真机实证）：运行时注册 receiver 必须显式声明导出标志，
        // 否则 SecurityException 直接打死 Activity。listenReceiver 只收同进程
        // EngineService 的内部广播 → NOT_EXPORTED（最小权限，符合 D-3 安全模型）。
        registerReceiver(listenReceiver, IntentFilter(EngineService.ACTION_LISTEN), Context.RECEIVER_NOT_EXPORTED)
        // t80：主通道——进程内直连监听（API 37 上隐式自广播对 NOT_EXPORTED 不派发）。
        EngineService.addUiObserver(serviceUiObserver)
    }

    override fun onResume() {
        super.onResume()
        // FR-SHK（PRD 6.6）：回前台重估通道 + 续装 + ADB 重连。
        ShellAccess.refresh()
        ShizukuInstaller.resumeAfterSettings()
        LocalAdb.onResume()
        // FR-SHK-2：Shizuku 13.6+/Android 11+ 可无线调试开机自启——未跑时提示一次。
        val st = ShellAccess.state()
        if (st is ShellAccess.ShellState.InstalledNotRunning && ShellAccess.bootTipApplicable && !ShellAccess.bootTipDismissed) {
            ShellAccess.dismissBootTip()
            android.widget.Toast.makeText(this,
                "Shizuku stops after reboot. With Shizuku 13.6+ you can enable wireless-debug auto-start " +
                "(Developer options -> Wireless debugging -> Pair device with wireless debugging, then start Shizuku).",
                android.widget.Toast.LENGTH_LONG).show()
        }
        if (engineUrl == null) {
            // m2a-keepalive：进程被杀重启后 Activity 重开，原因从落盘文件可见
            val failure = lastFailureText()
            if (failure != "unknown (no failure record)") {
                status.text = "engine exited: $failure — tap to restart"
                status.setTextColor(0xFFB22222.toInt())
                return
            }
        }
        // t80：Activity 重建/重开而服务已 listen 时，直接取进程级缓存（不依赖广播）。
        EngineService.lastEntryUrl?.let { cached ->
            if (engineUrl == null) handleServiceEvent(EngineService.ACTION_LISTEN, cached)
        }
        maybeStartService()
    }

    /** 单次装载周期只武装一次；退避重试走 handler 自己循环。 */
    private fun maybeStartService() {
        if (engineUrl != null) return
        // t73：被 AMS 拒的后台启动不算已武装——息屏/锁屏下 startService 必抛
        // ForegroundServiceStartNotAllowedException，若按 armed 守卫直接 return，
        // 解锁后 onResume 永远不再重试（旧口径 5 次退避烧完即终态）。
        if (engineStartArmed && !backgroundStartDeferred) return
        engineStartArmed = true
        startEngineService()
    }

    private fun startEngineService() {
        try {
            startService(Intent(this, EngineService::class.java).setAction(ACTION_START))
            backgroundStartDeferred = false
        } catch (e: Exception) {
            if (isBackgroundStartDenied(e)) {
                // t73/t11 根因分支（Android 12 / API 31，AMS 后台启动限制）：
                // 灭屏或锁屏冷启时本 Activity 不可见（无 resumed Activity）⇒ app 判后台 ⇒
                // startService 被 AMS 直接拒（真机 d25353bb 实测文案：
                // 'Not allowed to start service Intent … app is in background'），
                // EngineService 不被创建。此刻重试必然再被拒 ⇒ 不计 startAttempts、
                // 不 armListenTimeout，挂起等 Activity 回到前台（onResume /
                // onWindowFocusChanged(true)）再武装。
                Log.w(TAG, "background start not allowed (screen off / keyguard): ${e.javaClass.name}: ${e.message}; deferring until activity is visible")
                backgroundStartDeferred = true
                engineStartArmed = false
                return
            }
            // Android 12+：activity 后台化（keyguard/recents）时启动普通服务会被系统拒——
            // 不能让进程崩，退避重试等窗口焦点回来再启（t32 设备实测 FATAL 根因）。
            Log.w(TAG, "service start deferred: ${e.javaClass.name}: ${e.message}")
            armListenTimeout()
            return
        }
        armListenTimeout()
    }

    /**
     * Android 12+ 的后台启动拒绝（API 31 起 AMS 在 startService/startForegroundService 时即抛）。
     * t11 订正（真机 d25353bb 实测）：壳走的是普通 startService，AMS 拒的文案是
     * 'Not allowed to start service Intent … app is in background'（IllegalStateException 系），
     * 与 startForegroundService 路径的 ForegroundServiceStartNotAllowedException
     * （'Background start not allowed … app is in background'）是两条不同分支——
     * 首版只认后者，息屏冷启全部漏进退避路径烧完 5 次进终态。
     */
    private fun isBackgroundStartDenied(e: Exception): Boolean {
        if (e.javaClass.name.endsWith("ForegroundServiceStartNotAllowedException")) return true
        val msg = e.message ?: ""
        return msg.contains("Not allowed to start service", true) ||
            msg.contains("Background start not allowed", true) ||
            msg.contains("app is in background", true)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // t73：息屏唤醒/解锁拿到焦点同样是重武装点（armed 守卫已按 deferred 状态放行）。
        if (hasFocus && engineUrl == null) maybeStartService()
    }

    /** T111 口径：listen 不达即退避重启；终态留给 T110 失败文案。 */
    private fun armListenTimeout() {
        listenTimeout?.let { handler.removeCallbacks(it) }
        val timeout = object : Runnable {
            override fun run() {
                if (engineUrl != null) return
                // t80：广播丢失兜底——超时前先看服务缓存是否已有 entryUrl。
                EngineService.lastEntryUrl?.let { cached ->
                    Log.i(TAG, "listen timeout: using cached entryUrl from EngineService")
                    handleServiceEvent(EngineService.ACTION_LISTEN, cached)
                    return
                }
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

    /** t81：移除登录弹窗（JS window.close()/父页 popup.close() 或用户按返回键时）。 */
    private fun closeAuthPopup(popup: WebView? = authPopup) {
        if (popup == null) return
        if (popup !== authPopup) {
            runCatching { popup.destroy() }
            return
        }
        authPopup = null
        try {
            popup.stopLoading()
            popupLayer.removeAllViews()
            popupLayer.visibility = View.GONE
            popup.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "closeAuthPopup: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (authPopup != null) {
            Log.i(TAG, "back pressed: closing auth popup")
            closeAuthPopup()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onDestroy() {
        closeAuthPopup()
        super.onDestroy()
        unregisterReceiver(listenReceiver)
        EngineService.removeUiObserver(serviceUiObserver)
    }
}
