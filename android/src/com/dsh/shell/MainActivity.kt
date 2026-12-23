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
import android.webkit.WebView
import android.webkit.WebViewClient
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
            webViewClient = WebViewClient()
        }
        root.addView(status)
        root.addView(webView)
        setContentView(root)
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
