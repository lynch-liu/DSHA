package com.dsh.shell.trigger

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/**
 * M4 FR-AUTO：通知使用权判定（通知触发类规则的前置检查）。
 *
 * NotificationManager.getEnabledListenerPackages 为隐藏 API（android.jar 不可直调），
 * 走公开 Settings.Secure `enabled_notification_listeners`（冒号分隔的 `pkg/Component` 列表）；
 * 反射 getEnabledListenerPackages 作兜底。
 */
object NotificationAccess {
    /** 本应用是否已获通知使用权（通知触发类规则的前置）。 */
    fun isEnabled(context: Context): Boolean {
        val pkg = context.packageName
        val primary = runCatching {
            val listeners = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners",
            )
            listeners?.split(":")?.any { it.startsWith("$pkg/") } == true
        }.getOrDefault(false)
        if (primary) return true
        return runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val method = NotificationManager::class.java.getMethod("getEnabledListenerPackages", Context::class.java)
            val enabled = method.invoke(nm, context) as? List<*>
            enabled?.contains(pkg) == true
        }.getOrDefault(false)
    }

    /** 本应用的监听器组件（供系统「通知使用权」页直达）。 */
    fun listenerComponent(context: Context): ComponentName =
        ComponentName(context, com.dsh.shell.DshNotificationListener::class.java)
}
