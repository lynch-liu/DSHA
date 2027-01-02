package com.dsh.shell

import android.app.Notification
import android.app.RemoteInput
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.dsh.shell.CapabilityFileTools.Outcome

/** Notification tools: list active notifications (notification_list), dismiss one (notification_dismiss),
 * and reply to a direct-reply action (notification_reply).
 *
 * All three need the notification-listener permission; without it they report `unavailable`
 * with the settings hint. The system instantiates [DshNotificationListener]; it registers itself
 * here on connect so the bridge thread can reach the active-notification snapshot.
 */
internal object CapabilityNotificationTools {
    private const val TAG = "CapabilityNotificationTools"

    const val SERVICE_CLASS_NAME = "com.dsh.shell.DshNotificationListener"

    private const val DEFAULT_LIMIT = 50
    private const val MAX_LIMIT = 200
    private const val BODY_TEXT_CAP = 300

    @Volatile
    private var listener: DshNotificationListener? = null

    /** Called by [DshNotificationListener.onListenerConnected]. */
    fun bind(instance: DshNotificationListener) {
        listener = instance
    }

    /** Called by [DshNotificationListener.onListenerDisconnected]. */
    fun unbind() {
        listener = null
    }

    /** [notification_list]: snapshot the active notifications, optionally filtered by package. */
    fun list(args: Map<String, Any?>): Outcome {
        val svc = listener
        if (svc == null) {
            return Outcome.err(
                "unavailable",
                "notification listener not enabled: enable DSHA in Settings > Notifications > Notification access, or run: adb shell settings put secure enabled_notification_listeners com.dsh.shell/com.dsh.shell.DshNotificationListener",
            )
        }
        val limit = intArg(args, "limit", DEFAULT_LIMIT, MAX_LIMIT)
        val pkg = strArg(args, "package")
        return runCatching { svc.activeNotifications }
            .fold(
                { active -> renderList(active, pkg, limit) },
                { error -> Outcome.err("query_failed", "activeNotifications failed: ${error.message ?: error.javaClass.simpleName}") },
            )
    }

    /** [notification_dismiss]: cancel one active notification by its key. */
    fun dismiss(args: Map<String, Any?>): Outcome {
        val key = strArg(args, "key") ?: return Outcome.err("bad_args", "key is required (as reported by notification_list)")
        val svc = listener ?: return Outcome.err("unavailable", NOTIFICATION_LISTENER_HINT)
        return runCatching { svc.activeNotifications }
            .fold(
                { active ->
                    val sbn = active.firstOrNull { it.getKey() == key }
                        ?: return Outcome.err("not_found", "no active notification with key $key; run notification_list first")
                    runCatching { svc.cancelNotification(key, sbn.tag, sbn.id) }
                        .fold(
                            { Outcome.ok("dismissed $key") },
                            { error -> Outcome.err("dismiss_failed", error.message ?: error.javaClass.simpleName) },
                        )
                },
                { error -> Outcome.err("query_failed", "activeNotifications failed: ${error.message ?: error.javaClass.simpleName}") },
            )
    }

    /** [notification_reply]: deliver text to the first direct-reply action of one notification. */
    fun reply(args: Map<String, Any?>, call: CallContext? = null): Outcome {
        val key = strArg(args, "key") ?: return Outcome.err("bad_args", "key is required (as reported by notification_list)")
        val text = strArg(args, "text")?.takeIf { it.isNotBlank() }
            ?: return Outcome.err("bad_args", "text is required")
        val svc = listener ?: return Outcome.err("unavailable", NOTIFICATION_LISTENER_HINT)
        val sbn = runCatching { svc.activeNotifications }
            .fold(
                { active -> active.firstOrNull { it.getKey() == key } },
                { error -> return Outcome.err("query_failed", "activeNotifications failed: ${error.message ?: error.javaClass.simpleName}") },
            )
        if (sbn == null) {
            return Outcome.err("not_found", "no active notification with key $key; run notification_list first")
        }
        // A reply is a real side effect: re-check the call is still live right before sending.
        call?.ensureActive()
        val action = sbn.getNotification().actions?.firstOrNull { it.remoteInputs?.isNotEmpty() == true }
            ?: return Outcome.err("no_reply_action", "notification $key has no direct-reply action")
        val remoteInput = action.remoteInputs!!.first()
        val results = Bundle().apply { putString(remoteInput.resultKey, text) }
        // Hidden RemoteInput.addResultsToAction (Android P+): the system path that lets the
        // notifying app read the reply. Fall back to a plain action-intent send when reflection
        // is unavailable, and report which path ran.
        val viaAction = runCatching {
            RemoteInput::class.java
                .getDeclaredMethod("addResultsToAction", Notification.Action::class.java, Bundle::class.java)
                .apply { isAccessible = true }
                .invoke(null, action, results)
        }
        if (viaAction.isSuccess) {
            Log.i(TAG, "reply queued for $key via addResultsToAction")
            return Outcome.ok("reply queued for $key")
        }
        val reason = viaAction.exceptionOrNull()?.message ?: viaAction.exceptionOrNull()?.javaClass?.simpleName ?: "unknown"
        runCatching { action.actionIntent?.send() }
        Log.i(TAG, "reply delivered via action intent for $key (addResultsToAction unavailable: $reason)")
        return Outcome.ok("reply delivered via action intent for $key (addResultsToAction unavailable: $reason)")
    }

    private fun renderList(active: Array<StatusBarNotification>, pkg: String?, limit: Int): Outcome {
        val matched = if (pkg == null) active.toList() else active.filter { it.packageName == pkg }
        val shown = matched.take(limit)
        val lines = ArrayList<String>()
        val filter = if (pkg == null) "" else " (package=$pkg)"
        lines.add("notifications: ${active.size} showing ${shown.size}$filter")
        for ((index, sbn) in shown.withIndex()) {
            val notification = sbn.getNotification()
            lines.add("[${index + 1}] key=${sbn.key} pkg=${sbn.getPackageName()} ongoing=${sbn.isOngoing()} posted=${sbn.getPostTime()}")
            lines.add("    ${titleText(notification)}: ${bodyText(notification)}")
        }
        return Outcome.ok(lines.joinToString("\n"))
    }

    private fun titleText(notification: Notification): String {
        val extras = notification.extras ?: return ""
        return extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
    }

    private fun bodyText(notification: Notification): String {
        val extras = notification.extras ?: return ""
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val body = if (big.isNotEmpty()) big else text
        return if (body.length > BODY_TEXT_CAP) body.substring(0, BODY_TEXT_CAP) else body
    }

    private const val NOTIFICATION_LISTENER_HINT =
        "notification listener not enabled: enable DSHA in Settings > Notifications > Notification access, or run: adb shell settings put secure enabled_notification_listeners com.dsh.shell/com.dsh.shell.DshNotificationListener"

    private fun strArg(args: Map<String, Any?>, key: String): String? {
        val raw = args[key]?.toString().orEmpty()
        return raw.takeIf { it.isNotEmpty() }
    }

    private fun intArg(args: Map<String, Any?>, key: String, default: Int, cap: Int): Int {
        val raw = args[key]?.toString()?.trim().orEmpty()
        if (raw.isEmpty()) return default
        val value = raw.toIntOrNull() ?: return default
        return value.coerceIn(0, cap)
    }
}

/** Notification listener bound by [CapabilityNotificationTools]; keeps no state of its own. */
class DshNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        CapabilityNotificationTools.bind(this)
        Log.i("CapabilityNotificationTools", "notification listener connected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        // M4 FR-AUTO：通知触发类规则的事件源（通知触发由 TriggerHub 路由）。
        val title = sbn.notification?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = sbn.notification?.extras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString().orEmpty()
        com.dsh.shell.trigger.TriggerHub.notificationPosted(sbn.packageName, title, text)
    }

    override fun onListenerDisconnected() {
        CapabilityNotificationTools.unbind()
        super.onListenerDisconnected()
    }
}
