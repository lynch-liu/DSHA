package com.dsh.shell

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * T110 引导流（dev 冒烟口径）+ T107 WebView 壳。
 *
 * 引导：首启无引擎 -> EngineInstaller 从 assets 装载（进度提示），装完进引擎；
 *       已装 -> 直接拉起 :engine 前台服务。
 * WebView：android/host/listen 回报签名入口 URL 后 loadUrl（真实产品首屏）。
 * 壳不打开外部浏览器（--no-open 口径）；WebView 与引擎同进程（进程内托管）。
 */
class MainActivity : Activity() {
    companion object {
        private const val TAG = "ShellActivity"
        // t29：安装线程完成与 onResume 存在竞态（onResume 先于 6s 装载结束跑过 ->
        // engineReady 仍为 false，服务永不启动）。双触发 + 幂等守卫。
        @Volatile private var serviceStarted = false
        private fun maybeStartService(activity: MainActivity) {
            if (serviceStarted) return
            try {
                activity.startForegroundService(Intent(activity, EngineService::class.java))
            } catch (e: android.app.ForegroundServiceStartNotAllowedException) {
                Log.w(TAG, "FGS start denied -> startService fallback")
                try {
                    activity.startService(Intent(activity, EngineService::class.java))
                } catch (e2: Exception) {
                    Log.e(TAG, "service start FAILED: ${e2.message}")
                    return // onResume 会再试
                }
            } catch (e: Exception) {
                Log.e(TAG, "service start FAILED: ${e.message}")
                return
            }
            serviceStarted = true
        }
    }

    private lateinit var webView: WebView
    private lateinit var status: android.widget.TextView
    private var entryUrl: String? = null
    // t29：服务必须在 Activity 处于前台时启动——后台态（息屏/缓存）启动 FGS 与
    // startService 都被系统拒绝（实测 BackgroundServiceStartNotAllowedException）。
    // 安装线程完成装载后置位，onResume（Activity 可见）再拉服务。
    @Volatile private var engineReady = false

    private val listenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == EngineService.ACTION_LISTEN) {
                entryUrl = intent.getStringExtra(EngineService.EXTRA_ENTRY_URL)
                Log.i(TAG, "listen broadcast entryUrl=$entryUrl")
                entryUrl?.let { loadEngine(it) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = android.widget.TextView(this).apply {
            text = "starting engine…"
            setPadding(32, 32, 32, 32)
        }
        webView = WebView(this).apply { visibility = android.view.View.GONE }
        addContentView(webView, android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
        ))
        registerReceiver(listenReceiver, IntentFilter(EngineService.ACTION_LISTEN))

        Thread({
            status.text = "engine: installing from assets…"
            val dir = EngineInstaller.ensure(this)
            runOnUiThread { status.text = if (dir != null) "engine ready: ${dir.name}" else "engine install FAILED" }
            if (dir == null) return@Thread
            engineReady = true
            maybeStartService(this) // 双触发之一：装载完成即试（前台态则直接成功）
        }, "engine-orchestrator").apply { isDaemon = true; start() }
    }

    override fun onResume() {
        super.onResume()
        // 双触发之二：onResume（Activity 处于前台，系统允许服务启动）。竞态下
        // onResume 可能先于装载结束跑过，故不在此直接 return，而是等装载完成后再由
        // 安装线程触发；此处补一次窗口期内的重试（幂等）。
        if (engineReady) {
            engineReady = false
            maybeStartService(this)
        }
    }

    private fun loadEngine(url: String) {
        runOnUiThread {
            webView.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
            }
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    Log.i(TAG, "webview page finished: $url")
                }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    Log.i(TAG, "webview nav: ${request?.url}")
                    return false
                }
            }
            webView.visibility = android.view.View.VISIBLE
            status.text = "loading $url"
            Log.i(TAG, "webview loadUrl: $url")
            webView.loadUrl(url)
        }
    }

    override fun onDestroy() {
        unregisterReceiver(listenReceiver)
        webView.destroy()
        super.onDestroy()
    }
}
