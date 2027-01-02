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
import android.view.Gravity
import android.view.ViewGroup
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
import android.widget.ImageView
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
        private const val REQUEST_FILE_CHOOSER = 1001
        // M4 原生设置页（t13）：设置页 → 原生「引擎」管理页 / 自检页的跨页深链 extra。
        const val EXTRA_SHOW_ENGINE_PAGE = "dsh.show_engine_page"
        const val EXTRA_SHOW_DOCTOR = "dsh.show_doctor"
    }

    private lateinit var webView: WebView
    private lateinit var status: TextView
    private lateinit var popupLayer: FrameLayout
    // M4 品牌开屏（用户 m00386）：黑底 + logo 按原始像素 1:1 居中（不缩放）。
    // 系统开屏（API 31+）在 Theme.DSHA 里已配纯黑不显示图标；这里叠原生层补 logo。
    private var splashOverlay: View? = null
    private var splashShown = false
    private var authPopup: WebView? = null
    private var fileChooserCallback: android.webkit.ValueCallback<Array<Uri>>? = null
    private var originsCleaned = false
    private val handler = Handler(Looper.getMainLooper())

    private var engineUrl: String? = null
    // M4 FR-ENTRY（P0）：深链点击时引擎未就绪 → 目标暂存，listen 到达后补跳。
    private var pendingDeepLink: DeepLink.Target? = null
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
                val listeningUrl = value
                engineUrl = value
                listenTimeout?.let { handler.removeCallbacks(it) }
                listenTimeout = null
                startAttempts = 0
                Log.i(TAG, "engine listening: $engineUrl")
                status.text = ""
                status.visibility = View.GONE
                dismissSplash()
                loadEngine(listeningUrl)
                cleanOrphanWebOrigins(listeningUrl)
                // M4 FR-ENTRY（P1）：磁贴状态 + 动态快捷方式随引擎状态刷新。
                DshWidgetProvider.updateStatus(this, strKey("dsh_widget_engine_ready"))
                Shortcuts.reportDynamic(this, withSession = true)
                // 深链点击时引擎未就绪 → listen 到达后补跳，不静默丢入口。
                pendingDeepLink?.let {
                    loadEngine(DeepLink.webUrl(listeningUrl, it))
                    pendingDeepLink = null
                }
            }
            // m2a-keepalive：RestartPolicy 终态（有界重试耗尽）→ 原因可见 + 一键重启
            EngineService.ACTION_DIED -> {
                val reason = value ?: lastFailureText()
                engineUrl = null
                EngineService.lastEntryUrl = null
                Log.w(TAG, "engine died: $reason")
                dismissSplash() // 引擎失败也要撤开屏层，否则错误 UI 被黑层盖住
                status.visibility = View.VISIBLE
                status.setTextColor(DshUi.ERR)
                status.setOnClickListener { restartEngine() }
                status.text = "engine exited: $reason — tap to restart"
                // t71 F1：引擎管理页状态卡即时刷新（死亡不等下一轮询）。
                engineScreen?.onEngineDied()
                // M4 FR-ENTRY（P1）：磁贴状态同步引擎死亡。
                DshWidgetProvider.updateStatus(this, strKey("dsh_widget_engine_stopped"))
            }
        }
    }

    /** M4 品牌开屏撤除（幂等）：引擎 ready / 首帧画成 / 引擎死亡三条路径都会走到。 */
    private fun dismissSplash() {
        if (!splashShown) return
        splashShown = false
        splashOverlay?.let {
            (it.parent as? ViewGroup)?.removeView(it)
            splashOverlay = null
        }
    }

    /** m2a-keepalive UI 一键重启：stop+start 重走 maybeStartService 的完整武装路径。 */
    private fun restartEngine() {
        Log.i(TAG, "ui restart requested")
        status.text = "starting engine…"
        status.setTextColor(DshUi.TEXT3)
        status.visibility = View.VISIBLE
        runCatching { stopService(Intent(this, EngineService::class.java)) }
        startService(Intent(this, EngineService::class.java))
    }

    // ---- M4 FR-ENTRY（P0/P1/P2）：入口四件消费点 ----

    /** singleTask 复用实例：新深链/分享 intent 不再走 onCreate，从这里进。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleEntryIntent(intent)
        consumePageExtras(intent)
    }

    /**
     * M4 原生设置页（t13）：设置页 → 原生「引擎」管理页 / 自检页的跨页 extra 消费。
     * extra 是壳内部导航信号（区别于入口深链），onCreate 与 onNewIntent 两个入口都消费，
     * 保证 singleTask 复用实例时从设置页跳回也能落地。
     */
    private fun consumePageExtras(intent: Intent?) {
        val raw = intent ?: return
        when {
            raw.getBooleanExtra(EXTRA_SHOW_ENGINE_PAGE, false) -> showEnginePage()
            raw.getBooleanExtra(EXTRA_SHOW_DOCTOR, false) -> showDoctor()
        }
    }

    /**
     * 入口 intent 统一消费：[DeepLink] 深链（通知点击/磁贴/快捷方式）与
     * ACTION_SEND 分享目标（文本分享进 DSHA 会话，正文进程内持有不落盘）。
     */
    private fun handleEntryIntent(intent: Intent?) {
        val raw = intent ?: return
        when (raw.action) {
            Intent.ACTION_SEND -> {
                val text = raw.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
                if (text.isBlank()) {
                    Log.w(TAG, "share target: empty EXTRA_TEXT, ignored")
                    return
                }
                SharedText.hold(text)
                enterDeepLink(DeepLink.Target(DeepLink.Page.SHARE, null, emptyList()))
            }
            Intent.ACTION_VIEW -> {
                val target = DeepLink.parse(raw.data) ?: run {
                    Log.w(TAG, "deep link: unparseable ${raw.data}, ignored")
                    return
                }
                enterDeepLink(target)
            }
        }
    }

    /**
     * 深链落地：设置页走原生 [SettingsActivity]（M4 t13 口径——必须在 DSH 环境外达成的
     * 配置全部收纳进原生页，不经 WebView）；其余页面引擎就绪直接跳 web 目标，
     * 未就绪暂存，listen 到达后补跳。
     */
    private fun enterDeepLink(target: DeepLink.Target) {
        Log.i(TAG, "deep link: page=${target.page} id=${target.id}")
        when (target.page) {
            DeepLink.Page.SETTINGS -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                return
            }
            DeepLink.Page.PERMISSIONS -> {
                val permIntent = Intent(this, PermissionActivity::class.java)
                target.id?.takeIf { it.isNotBlank() }?.let { permIntent.putExtra("item", it) }
                startActivity(permIntent)
                return
            }
            DeepLink.Page.AUTOMATION -> {
                startActivity(Intent(this, AutomationActivity::class.java))
                return
            }
            DeepLink.Page.ENGINE -> {
                showEnginePage()
                return
            }
            DeepLink.Page.DIAGNOSTICS -> {
                showDoctor()
                return
            }
            else -> {
                // 回到 Web 界面落点时收起原生子页（引擎页/诊断页），避免盖住会话。
                enginePage?.visibility = View.GONE
                doctorView?.visibility = View.GONE
                webView.visibility = View.VISIBLE
            }
        }
        val current = engineUrl
        if (current != null) {
            loadEngine(DeepLink.webUrl(current, target))
        } else {
            pendingDeepLink = target
            // 深链点击但引擎没起：顺手把引擎拉起来（入口口径：点了就该到）。
            if (!engineStartArmed) restartEngine()
        }
    }

    private fun lastFailureText(): String {
        return runCatching {
            java.io.File(filesDir, "engine-last-failure.txt").readText().trim()
        }.getOrDefault("unknown (no failure record)")
    }

    // ---- m2a-keepalive ReliabilityDoctor（判据⑤：4 类问题状态 + 可执行入口） ----
    private var doctorView: LinearLayout? = null

    // ---- M3/t6：原生「引擎」管理页（PRD §7.4；网页是引擎的一部分，只有外壳能动引擎目录） ----
    private var enginePage: LinearLayout? = null
    private var engineScreen: EngineManagementScreen? = null

    private fun showEnginePage() {
        if (enginePage == null) {
            val page = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(DshUi.BG)
                visibility = View.GONE
            }
            // t71：返回按钮换 DSH 口径（Outline Md + chevron_left）。
            page.addView(DshUi.button(
                this, strKey("dsh_main_back_web"), DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.MD,
            ) {
                page.visibility = View.GONE
                webView.visibility = View.VISIBLE
            }.apply {
                compoundDrawablePadding = DshUi.dp(this@MainActivity, 4)
                setCompoundDrawablesRelativeWithIntrinsicBounds(
                    resources.getIdentifier("ic_dsh_chevron_left", "drawable", packageName), 0, 0, 0,
                )
            })
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val lp = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                )
                layoutParams = lp
            }
            page.addView(content)
            val root = webView.parent as? android.widget.LinearLayout
            root?.addView(
                page,
                android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ),
            )
            // t71：引擎 URL 经闭包注入（engineUrl 私有字段）。
            engineScreen = EngineManagementScreen(this, content) { engineUrl }.also { it.build() }
            enginePage = page
        }
        dismissSplash()
        doctorView?.visibility = View.GONE
        webView.visibility = View.GONE
        enginePage?.visibility = View.VISIBLE
    }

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
        dismissSplash()
        enginePage?.visibility = View.GONE
        doctorView?.visibility = View.VISIBLE
        webView.visibility = View.GONE
    }

    private fun hideDoctor() {
        doctorView?.visibility = View.GONE
        webView.visibility = View.VISIBLE
    }

    private fun buildDoctor(): LinearLayout {
        // t71：诊断页改 DSH 行样式（卡片 + 状态点 + Outline Sm 按钮，替代灰底默认按钮）。
        val pm = getSystemService(PowerManager::class.java)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(DshUi.BG)
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }
        layout.addView(DshUi.pageTitle(this, strKey("dsh_doctor_title")).apply {
            setPadding(DshUi.dp(this@MainActivity, 16), DshUi.dp(this@MainActivity, 12), DshUi.dp(this@MainActivity, 16), DshUi.dp(this@MainActivity, 4))
        })
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // ① 后台限制：前台服务声明 + t73 挂起-可见重试口径
        card.addView(doctorRow(strKey("dsh_doctor_row1_title"), strKey("dsh_doctor_row1_state"), strKey("dsh_doctor_open_details"), true) { openAppDetails() })
        // ② 电池优化：可执行入口 = 申请豁免
        val batteryState = if (pm?.isIgnoringBatteryOptimizations(packageName) == true) {
            strKey("dsh_doctor_battery_exempt")
        } else {
            strKey("dsh_doctor_battery_not_exempt")
        }
        card.addView(doctorRow(strKey("dsh_doctor_row2_title"), batteryState, strKey("dsh_doctor_request_exempt"), pm?.isIgnoringBatteryOptimizations(packageName) == true) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        })
        // ③ 自启：ColorOS 无公开 API，手动入口 + 其余 ROM 未验登记
        card.addView(doctorRow(strKey("dsh_doctor_row3_title"), strKey("dsh_doctor_row3_state"), strKey("dsh_doctor_open_details"), false) { openAppDetails() })
        // ④ 权限：运行时授予状态 + 打开权限页
        val permGranted = doctorPermissionGranted()
        card.addView(doctorRow(strKey("dsh_doctor_row4_title"), doctorPermissionState(), strKey("dsh_doctor_open_perm_page"), permGranted) {
            startActivity(Intent(this, PermissionActivity::class.java))
        })
        // ⑤ D-11 ② 局域网访问：默认关；开启需选 IP + 风险披露 + 重启引擎生效
        val lanState = if (LanAccess.isEnabled(this)) {
            strKeyFmt("dsh_doctor_lan_on", LanAccess.getHost(this))
        } else {
            strKey("dsh_doctor_lan_off")
        }
        card.addView(doctorRow(strKey("dsh_doctor_row5_title"), lanState, strKey("dsh_doctor_lan_settings"), LanAccess.isEnabled(this)) {
            showLanSettingsDialog()
        })
        layout.addView(DshUi.card(this, card))
        // 返回行（Outline Md）。
        layout.addView(DshUi.button(
            this, strKey("dsh_doctor_back"), DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.MD,
        ) { hideDoctor() })
        return layout
    }

    /** t71：诊断行 = 状态点 + 标题（TEXT 14 Bold）+ 状态（TEXT3 12）+ Outline Sm 操作按钮。 */
    private fun doctorRow(
        title: String,
        state: String,
        actionLabel: String,
        okState: Boolean,
        action: () -> Unit,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, DshUi.dp(this@MainActivity, 12), 0, DshUi.dp(this@MainActivity, 12))
        }
        row.addView(DshUi.stateDot(this, okState))
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = DshUi.dp(this@MainActivity, 10)
            }
        }
        textCol.addView(TextView(this).apply {
            text = title
            setTextColor(DshUi.TEXT)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        textCol.addView(TextView(this).apply {
            text = state
            setTextColor(DshUi.TEXT3)
            textSize = 12f
            setPadding(0, DshUi.dp(this@MainActivity, 2), 0, 0)
        })
        row.addView(textCol)
        row.addView(DshUi.button(this, actionLabel, DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.SM) { action() })
        return row
    }

    /** ④ 权限行状态点口径：关键运行时权限全授权 = 绿。 */
    private fun doctorPermissionGranted(): Boolean {
        val ids = arrayOf(
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.ACCESS_NOTIFICATION_POLICY",
            "android.permission.WRITE_SETTINGS",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.READ_CONTACTS",
        )
        return ids.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    /**
     * D-11 ② 局域网访问设置弹窗：开关（默认关）+ 风险披露 + 自选局域网 IP +
     * 对外 URL（带 token）展示。保存后重启引擎使 --host/--trusted-host 生效。
     */
    private fun showLanSettingsDialog() {
        val ips = LanAccess.enumerateLanIps()
        val switch = Switch(this).apply {
            isChecked = LanAccess.isEnabled(this@MainActivity)
            text = strKey("dsh_lan_switch_label")
        }
        val riskText = TextView(this).apply {
            text = strKey("dsh_lan_risk")
            textSize = 12f
            setTextColor(DshUi.TEXT3)
        }
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            if (ips.isEmpty()) listOf(strKey("dsh_lan_no_addr")) else ips,
        )
        // 已存 host 不在当前枚举里（Wi-Fi 换网）：保留原值一行备查。
        val savedHostNotice = if (ips.isNotEmpty() && LanAccess.getHost(this) !in ips) {
            TextView(this).apply {
                text = strKeyFmt("dsh_lan_saved_host_not_in_list", LanAccess.getHost(this@MainActivity))
                textSize = 12f
                setTextColor(DshUi.TEXT3)
            }
        } else null
        val selectLabel = TextView(this).apply {
            text = strKey("dsh_lan_select_addr")
            textSize = 13f
            setTextColor(DshUi.TEXT)
        }
        val urlHint = TextView(this).apply {
            textSize = 12f
            setTextColor(DshUi.TEXT3)
        }
        fun refreshUrl() {
            val host = if (switch.isChecked && ips.isNotEmpty()) ips[spinner.selectedItemPosition] else ""
            val url = if (host.isNotBlank()) LanAccess.lanUrl(engineUrl, host) else null
            urlHint.text = url ?: strKey("dsh_lan_url_hint")
        }
        switch.setOnCheckedChangeListener { _, _ -> refreshUrl() }
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) = refreshUrl()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        refreshUrl()
        // t71：局域网设置弹窗换 DSH 深色对话框（开关 + 风险 + Spinner + URL 提示）。
        DshUi.darkDialog(
            this,
            strKey("dsh_lan_dialog_title"),
            body = { content ->
                content.addView(switch)
                content.addView(riskText)
                savedHostNotice?.let(content::addView)
                content.addView(selectLabel)
                content.addView(spinner)
                content.addView(urlHint)
            },
            buttons = listOf(
                DshUi.BtnVariant.PRIMARY to (strKey("dsh_lan_save_restart") to {
                    val host = if (switch.isChecked && ips.isNotEmpty()) ips[spinner.selectedItemPosition] else ""
                    LanAccess.setEnabled(this, switch.isChecked, host)
                    restartEngine()
                }),
                DshUi.BtnVariant.OUTLINE to (strKey("dsh_lan_cancel") to {}),
            ),
        )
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
        return strKeyFmt("dsh_doctor_perm_state", granted, ids.size)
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
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(DshUi.SURFACE)
            setTextColor(DshUi.TEXT3)
            setPadding(DshUi.dp(this@MainActivity, 16), DshUi.dp(this@MainActivity, 10), DshUi.dp(this@MainActivity, 16), DshUi.dp(this@MainActivity, 10))
            text = ""
            visibility = View.GONE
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
        // 壳 UI 2.0（t2）：主页顶部三按钮（引擎管理 / 自检 / 悬浮球开关）移除——
        // 引擎管理与自检入口收进设置页（EXTRA_SHOW_ENGINE_PAGE / EXTRA_SHOW_DOCTOR，
        // 既有深链契约不变），悬浮球开关进设置页「Shizuku·ADB」子页。
        // m2a-keepalive 判据⑤：体检容器不在 onCreate 预建空占位（t80 根因：非空占位让
        // showDoctor 的首次构建分支永远不成立）；从设置页跳自检时 showDoctor() 懒构建并挂载。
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
        // 状态栏避开系统栏，正常态不占顶栏高度（status 默认 GONE，仅异常/重试时显示）。
        DshUi.applySystemBarInsets(root, 0, 0)
        root.setBackgroundColor(DshUi.BG)
        // M4 品牌开屏（用户 m00386）：黑底填满整屏 + logo 等比缩放居中。
        // 叠加在 popupLayer 之上；引擎 ready / 首帧 / 引擎死亡任一路径撤层（dismissSplash）。
        splashOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(ImageView(this@MainActivity).apply {
                // getIdentifier 而非 R：no-Gradle 管线不产 R 类，名字查 id 等价。
                val resId = resources.getIdentifier("splash_logo", "drawable", packageName)
                if (resId != 0) setImageResource(resId)
                // 如实描述（t7 修正旧注释）：无 scaleType + wrap_content 并不保证 1:1——
                // qa t5 真机实测 logo 以约 0.703 等比缩放后居中（受 drawable 密度桶与
                // 可用区域影响），旧注释声称「原始像素 1:1 不缩放」与实测不符。
                // 是否改为严格 1:1 不缩放留用户拍板，本任务只改注释、不改行为。
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ).apply { gravity = Gravity.CENTER }
            })
        }
        splashShown = true
        addContentView(splashOverlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // m2a-keepalive：状态栏点按 = 引擎不在时一键重启
        status.setOnClickListener { if (engineUrl == null) restartEngine() }
        // M4 FR-ENTRY（P0/P1/P2）：入口四件统一消费点——深链（通知点击/磁贴/快捷方式）
        // 与分享目标（ACTION_SEND）都在这里落地；singleTask 下新 intent 走 onNewIntent。
        handleEntryIntent(intent)
        // M4 原生设置页（t13）：设置页 → 原生「引擎」管理页 / 自检页跨页 extra 同点消费。
        consumePageExtras(intent)
        // t33：dev/local 构建口径开启 WebView CDP 调试（真机验证 plugin bundle 加载）。
        WebView.setWebContentsDebuggingEnabled(true)
        // t33：WebView 侧 CSP 放行 loopback 多源（壳层可控，dev/local 构建口径）。
        // t32 补跑 BLOCKED 根因：plugin bundle 以多源 URL（localhost/127.0.0.1/多端口）
        // 加载，不满足 WebView 侧 script-src，SPA 未挂载、14 工具注册不可验证。
        // 引擎响应头 csp=null、SPA 静态 index 无 CSP meta——壳层在主文档响应注入
        // permissive CSP meta：script-src/connect-src 放行 loopback 多源。
        webView.webViewClient = object : WebViewClient() {
            // t17（FR-SET-4）：WebView 内深链导航拦截——android-settings 插件区块的
            // 「打开原生设置」按钮跳 dshdroid://settings。顶层导航先经本回调：命中
            // dshdroid:// scheme 即路由到壳落点（设置页=原生 SettingsActivity），
            // return true 阻止 WebView 自己去加载未知 scheme（否则白屏/报错页）。
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest,
            ): Boolean {
                val uri = request.url
                if (uri == null || !DeepLink.isDshLink(uri)) return false
                val target = DeepLink.parse(uri) ?: run {
                    Log.w(TAG, "web deep link: unparseable ${uri}, ignored")
                    return true
                }
                enterDeepLink(target)
                return true
            }
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                // FR-COMPAT-1（M4，t7 修复）：插件资产兼容层必须挂在主帧判断**之前**——
                // 字体/图片/fetch 等子资源请求不是主帧请求，提前 return super 会让
                // PluginAssetCompat.intercept 永远收不到子资源，裸根相对资产 URL
                // （/<pkg>/assets/...、<pkg>/fonts/...）全部 404。兼容层自身按
                // loopback 主机 + 资产形态 + 扩展名白名单 + 物理文件存在四重判定，
                // 未命中返回 null 放行，对主帧流量无副作用。
                PluginAssetCompat.intercept(request, filesDir)?.let { return it }
                // t83：皮肤插件账号身份桥的请求期兼容重写（见 PluginAssetCompat.interceptBundle）。
                PluginAssetCompat.interceptBundle(request, filesDir)?.let { return it }
                // t81：CSP 注入只针对本机引擎主文档；外站（OAuth 授权页等）原样交给
                // WebView，否则会把只放行 loopback 的 CSP 注入 platform.deepseek.com
                // 把登录页脚本全拦死——故 CSP 分支仍只走主帧。
                if (!request.isForMainFrame) return super.shouldInterceptRequest(view, request)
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
                // t82：LAN 模式改经回环中继后本策略重新生效——WebUI 大量图标是 data: SVG，
                // 默认回退 default-src 会把它们全部拦掉（console "Loading the image 'data:image/svg+xml…' blocked"），
                // 显式放行 img-src/font-src 的 data:/blob: 内联资源（仅资源加载，不放宽脚本）。
                // t83：账号头像由上游/皮肤插件以 https 远程图片加载（如 static.deepseek.com/user-avatar/…），
                // 原 img-src 只放行 loopback，头像被 CSP 拦掉（AccountAvatar status=failed）。仅对图片放宽 https:。
                val cspDirectives = "default-src 'self' http://127.0.0.1:* http://localhost:* 'unsafe-inline' 'unsafe-eval'; " +
                    "img-src 'self' data: blob: https: http://127.0.0.1:* http://localhost:*; " +
                    "font-src 'self' data: http://127.0.0.1:* http://localhost:*; " +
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

            // M4 品牌开屏：首帧真正画出来后撤掉开屏层（引擎 ready 到首帧之间的空档
            // 由黑底 logo 层兜住，撤层后 WebUI 接管整屏）。
            override fun onPageFinished(view: WebView?, url: String?) {
                dismissSplash()
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                Log.i(TAG, "console ${consoleMessage.messageLevel()}: ${consoleMessage.message()}")
                return true
            }

            // UX-FILE-1：<input type=file>（聊天附件/图片、技能/插件 ZIP 导入）。WebView 未实现
            // onShowFileChooser 时点击静默无反应；按页面 accept/multiple 拉起系统文件选择器。
            override fun onShowFileChooser(
                view: WebView?,
                callback: android.webkit.ValueCallback<Array<Uri>>?,
                params: FileChooserParams?,
            ): Boolean {
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = callback
                val intent = runCatching { params?.createIntent() }.getOrNull()
                    ?: Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }
                intent.addCategory(Intent.CATEGORY_OPENABLE)
                if (params?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(Intent.createChooser(intent, null), REQUEST_FILE_CHOOSER)
                    true
                } catch (e: Exception) {
                    Log.w(TAG, "file chooser unavailable: ${e.message}")
                    fileChooserCallback = null
                    false
                }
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
        // UX-BACK-1：targetSdk 36 在 Android 16+ 默认启用预测性返回，onBackPressed 不再被调用
        // （登录弹窗/引擎页/诊断页按返回直接退出）。改走 OnBackInvokedDispatcher。
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
        ) { handleBack() }
    }

    override fun onResume() {
        super.onResume()
        // FR-SHK（PRD 6.6）：回前台重估通道 + 续装 + ADB 重连。
        ShellAccess.refresh()
        // FR-COMPAT-1（M4）：回前台重扫插件资产兼容清单——插件新装/更新后自动纳入纠正。
        PluginAssetCompat.scan(filesDir)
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
                status.setTextColor(DshUi.ERR)
                status.visibility = View.VISIBLE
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
                    status.setTextColor(DshUi.ERR)
                    status.visibility = View.VISIBLE
                    engineStartArmed = false // 允许用户点按后重新武装
                    return
                }
                val delay = minOf(BASE_BACKOFF_MS * (1L shl (startAttempts - 1)), 30_000L)
                status.text = "engine not responding — retry in ${delay / 1000}s (attempt $startAttempts/$MAX_START_ATTEMPTS)"
                status.setTextColor(DshUi.WARN)
                status.visibility = View.VISIBLE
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
            status.setTextColor(DshUi.ERR)
            status.visibility = View.VISIBLE
            return
        }
        webView.loadUrl(url)
    }

    /**
     * BUG-PERSIST-2 善后：旧版每次重启换端口，遗留大量孤儿回环 origin 的 IndexedDB/存储。
     * 仅当本次就是固定端口（或 LAN 8787）时清理其他回环 origin；端口被占回退临时端口
     * 的那次启动绝不清理（否则会删掉固定端口下的真实数据）。每进程一次。
     */
    private fun cleanOrphanWebOrigins(url: String) {
        if (originsCleaned) return
        val port = runCatching { Uri.parse(url).port }.getOrDefault(-1)
        val stable = runCatching {
            java.io.File(filesDir, LoopbackPort.FILE_NAME).readText().trim().toInt()
        }.getOrDefault(-1)
        if (port <= 0 || (port != stable && port != LoopbackPort.LAN_PORT)) return
        originsCleaned = true
        runCatching {
            val storage = android.webkit.WebStorage.getInstance()
            storage.getOrigins { map ->
                val origins = (map as? Map<*, *>)?.keys?.mapNotNull { it as? String }.orEmpty()
                val orphans = LoopbackPort.orphanOrigins(origins, port)
                orphans.forEach { storage.deleteOrigin(it) }
                if (orphans.isNotEmpty()) Log.i(TAG, "cleaned ${orphans.size} orphan loopback origins")
            }
        }.onFailure { Log.w(TAG, "orphan origin cleanup failed: ${it.message}") }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQUEST_FILE_CHOOSER) {
            val cb = fileChooserCallback
            fileChooserCallback = null
            val uris = if (resultCode == Activity.RESULT_OK) {
                data?.clipData?.let { clip -> Array(clip.itemCount) { clip.getItemAt(it).uri } }
                    ?: WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            } else null
            cb?.onReceiveValue(uris)
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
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
        handleBack()
    }

    /**
     * 返回键口径（桌面版心智）：登录弹窗 → 诊断页 → 引擎页 → WebUI 同源历史后退 →
     * 退到后台（moveTaskToBack，保留 WebView 状态与对话进度，回来不重载）。
     */
    private fun handleBack() {
        when {
            authPopup != null -> {
                Log.i(TAG, "back: closing auth popup")
                closeAuthPopup()
            }
            doctorView?.visibility == View.VISIBLE -> hideDoctor()
            enginePage?.visibility == View.VISIBLE -> {
                enginePage?.visibility = View.GONE
                webView.visibility = View.VISIBLE
            }
            webView.visibility == View.VISIBLE && canGoBackSameOrigin() -> webView.goBack()
            else -> moveTaskToBack(true)
        }
    }

    private fun canGoBackSameOrigin(): Boolean {
        if (!webView.canGoBack()) return false
        val list = webView.copyBackForwardList()
        val prev = list.getItemAtIndex(list.currentIndex - 1)?.url ?: return false
        val cur = engineUrl ?: return false
        val origin = { u: String -> Regex("^https?://[^/]+").find(u)?.value }
        return origin(prev) != null && origin(prev) == origin(cur)
    }

    override fun onDestroy() {
        closeAuthPopup()
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        super.onDestroy()
        unregisterReceiver(listenReceiver)
        EngineService.removeUiObserver(serviceUiObserver)
    }
}
