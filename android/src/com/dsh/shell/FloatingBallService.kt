package com.dsh.shell

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * M4 FR-ENTRY（P1）：悬浮球（overlay）。
 *
 * 权限：SYSTEM_ALERT_WINDOW（Manifest 已声明；运行时经「显示在其他应用上层」授予，
 * MainActivity 的悬浮球开关在无权时跳系统设置页）。
 *
 * 交互：拖动移动；点按唤出主界面（[DeepLink] `dshdroid://open`，singleTask 复用实例）；
 * 长按 500ms 收起球并停服务。窗口 TYPE_APPLICATION_OVERLAY（API 26+ 口径，minSdk 34）。
 */
class FloatingBallService : Service() {
    companion object {
        private const val TAG = "FloatingBall"
        private const val BALL_SIZE_DP = 52
        private const val LONG_PRESS_MS = 500L
        private const val NOTIF_ID = 0x4F42 // 'OB'

        @Volatile
        private var running = false

        fun isRunning(): Boolean = running

        fun hasPermission(context: Context): Boolean = SettingsCompat.canDrawOverlays(context)

        fun start(context: Context) {
            if (running) return
            if (!hasPermission(context)) {
                Log.w(TAG, "start without overlay permission")
                return
            }
            context.startService(Intent(context, FloatingBallService::class.java))
        }

        fun stop(context: Context) {
            if (!running) return
            context.stopService(Intent(context, FloatingBallService::class.java))
        }
    }

    private var ball: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var longPressHandler: Handler? = null
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var longPressFired = false

    override fun onCreate() {
        super.onCreate()
        running = true
        val size = (BALL_SIZE_DP * resources.displayMetrics.density).toInt()
        val label = TextView(this).apply {
            text = "D"
            // 无障碍：悬浮球 TalkBack 名称（FR-ENTRY a11y）。
            contentDescription = strKey("dsh_floating_ball")
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF138A4A.toInt())
                setStroke(2, Color.WHITE)
            }
            setPadding(size / 6, size / 6, size / 6, size / 6)
        }
        val lp = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 400
        }
        ball = label
        params = lp
        label.setOnTouchListener { _, event -> onTouch(event); true }
        runCatching { windowManager().addView(label, lp) }
            .onFailure { Log.e(TAG, "addView failed: ${it.javaClass.simpleName}: ${it.message}") }
        Log.i(TAG, "floating ball shown (${size}px)")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 悬浮球是用户可见常驻控件：API 34 前台服务需 FOREGROUND_SERVICE_SPECIAL_USE
        //（Manifest 已声明 + PROPERTY_SPECIAL_USE_FGS_SUBTYPE 口径同 EngineService）。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val channel = android.app.NotificationChannel(
                ShellNotifications.CHANNEL_ID,
                strKey("dsh_floating_ball_channel"),
                android.app.NotificationManager.IMPORTANCE_LOW,
            )
            nm.createNotificationChannel(channel)
            val notif = android.app.Notification.Builder(this, ShellNotifications.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_close_clear_cancel)
                .setContentTitle(strKey("dsh_floating_ball_desc"))
                .setContentText(strKey("dsh_floating_ball_notif"))
                .setOngoing(true)
                .build()
            startForeground(NOTIF_ID, notif)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        longPressHandler?.removeCallbacksAndMessages(null)
        ball?.let { runCatching { windowManager().removeView(it) } }
        ball = null
        params = null
        Log.i(TAG, "floating ball removed")
        super.onDestroy()
    }

    private fun onTouch(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                moved = false
                longPressFired = false
                longPressHandler?.removeCallbacksAndMessages(null)
                longPressHandler = Handler(mainLooper).apply {
                    postDelayed({
                        longPressFired = true
                        stopSelf()
                    }, LONG_PRESS_MS)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) {
                    moved = true
                    longPressHandler?.removeCallbacksAndMessages(null)
                }
                params?.let { p ->
                    p.x += dx.toInt()
                    p.y += dy.toInt()
                    downX = event.rawX
                    downY = event.rawY
                    runCatching { windowManager().updateViewLayout(ball!!, p) }
                }
            }
            MotionEvent.ACTION_UP -> {
                longPressHandler?.removeCallbacksAndMessages(null)
                if (!moved && !longPressFired) openMain()
            }
            MotionEvent.ACTION_CANCEL -> longPressHandler?.removeCallbacksAndMessages(null)
        }
        return true
    }

    private fun openMain() {
        runCatching { startActivity(DeepLink.intent(this, DeepLink.Target(DeepLink.Page.OPEN, null, emptyList()))) }
            .onFailure { Log.w(TAG, "open main failed: ${it.javaClass.simpleName}: ${it.message}") }
    }

    private fun windowManager() = getSystemService(Context.WINDOW_SERVICE) as WindowManager
}

/** API 26+ canDrawOverlays 单点封装（无 androidx，minSdk 34 直接可用）。 */
internal object SettingsCompat {
    fun canDrawOverlays(context: Context): Boolean =
        android.provider.Settings.canDrawOverlays(context)
}
