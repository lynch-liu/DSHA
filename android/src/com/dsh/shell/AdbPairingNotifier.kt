package com.dsh.shell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * FR-SHK-3 (PRD 6.6) · 配对通知：无线调试配对码经通知栏 RemoteInput 直接回传（不用离开
 * DSH）。移植自 DSH-Android core/platform/adb/AdbPairingNotifier.kt（Apache-2.0）。
 * 只用 framework API（minSdk 31，不引 androidx 依赖）。
 */
object AdbPairingNotifier {
    private const val CHANNEL_ID = "adb_pairing"

    enum class Kind { Off, InvalidCode, Failed }

    fun showWaiting() = post("Pairing", "Waiting for the pairing code…", null, false)

    fun showCodeEntry(port: Int?) {
        val text = if (port == null) "Enter the 6-digit pairing code from Developer options."
            else "Enter the 6-digit pairing code shown next to port $port."
        post("Pairing", text, port, true)
    }

    fun showBusy() = post("Pairing", "Pairing already in progress…", null, false)

    fun showFailed(kind: Kind, port: Int?) {
        val text = when (kind) {
            Kind.Off -> "Wireless debugging is off: turn it on in Developer options, then pair again."
            Kind.InvalidCode -> "That is not a 6-digit code."
            Kind.Failed -> "Pairing failed. Check the code and try again."
        }
        post("Pairing", text, port, true)
    }

    fun showDone(connected: Boolean = false) {
        cancel()
        val m = context()?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val text = if (connected) "Paired and connected." else "Paired. You can now run commands."
        val ctx = context() ?: return
        val n = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle("ADB").setContentText(text)
            .setAutoCancel(true).setOnlyAlertOnce(true).build()
        m.notify(NOTIF_ID, n)
    }

    fun cancel() { context()?.let { c ->
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIF_ID)
    } }

    private fun post(title: String, text: String, port: Int?, codeEntry: Boolean) {
        val ctx = context() ?: return
        val m = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannel(m)
        val builder = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle(title).setContentText(text)
            .setOnlyAlertOnce(true).setOngoing(codeEntry)
        if (codeEntry) {
            val reply = RemoteInput.Builder(KEY_CODE).setLabel("Pairing code").build()
            val pi = PendingIntent.getBroadcast(ctx, NOTIF_ID, Intent(ACTION_CODE).putExtra(EXTRA_PORT, port),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
            builder.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_save, "Enter code", pi).build())
            builder.setRemoteInputHistory(arrayOf(""))
        } else {
            builder.setOngoing(false).setAutoCancel(true)
        }
        m.notify(NOTIF_ID, builder.build())
    }

    private fun ensureChannel(m: NotificationManager) {
        if (Build.VERSION.SDK_INT >= 26 && m.getNotificationChannel(CHANNEL_ID) == null) {
            m.createNotificationChannel(NotificationChannel(CHANNEL_ID, "ADB pairing", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun context(): Context? = AppContext.get()

    const val NOTIF_ID = 20
    const val KEY_CODE = "adb_pairing_code"
    const val ACTION_CANCEL = "com.dsh.shell.ADB_PAIRING_CANCEL"
    const val ACTION_CODE = "com.dsh.shell.ADB_PAIRING_CODE"
    const val EXTRA_PORT = "port"
}
