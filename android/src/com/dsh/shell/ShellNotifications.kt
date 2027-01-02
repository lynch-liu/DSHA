package com.dsh.shell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.util.Log

/**
 * M4 FR-ENTRY（P0）：通知深链生产者。
 *
 * 引擎事件 / 分享接收 / 悬浮球提示等壳侧通知统一走 [notifyDeepLink]：
 * 通知 contentIntent = [DeepLink.intent]，点击即以 `dshdroid://` 深链唤出主界面
 * 并路由到对应会话/页面（singleTask 复用实例）。
 *
 * 无 androidx 管线：框架 Notification.Builder（minSdk 34，channel 构造直用）。
 */
object ShellNotifications {
    private const val TAG = "ShellNotif"
    const val CHANNEL_ID = "dsh_entry_links"
    private const val NOTIF_BASE = 0x4E49 // 'NI'

    /** 通知 id = 基址 + 序号（不同入口互不覆盖）。 */
    internal fun notifId(ordinal: Int): Int = NOTIF_BASE + ordinal

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.strKey("dsh_sh_entry"),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "DSHA entry deep links (session / page / share)"
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * 发一条带深链的通知。id 相同则覆盖（更新）旧通知。
     * 返回通知 id；构建失败返回 -1（不抛，入口功能不得打死进程）。
     */
    @JvmOverloads
    fun notifyDeepLink(
        context: Context,
        title: String,
        text: String,
        target: DeepLink.Target,
        notifId: Int = notifId(0),
    ): Int {
        return try {
            ensureChannel(context)
            val pi = PendingIntent.getActivity(
                context,
                notifId,
                DeepLink.intent(context, target),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val builder = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_help)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as NotificationManager
            manager.notify(notifId, builder.build())
            Log.i(TAG, "notify deep link: $title -> ${target.label} (id=$notifId)")
            notifId
        } catch (e: Exception) {
            Log.w(TAG, "notifyDeepLink failed: ${e.javaClass.simpleName}: ${e.message}")
            -1
        }
    }
}
