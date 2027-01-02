package com.dsh.shell

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.util.Log
import android.widget.RemoteViews

/**
 * M4 FR-ENTRY（P1）：主屏磁贴（AppWidget）。
 *
 * 布局 res/layout/dsh_widget.xml（引擎状态文案 + 打开入口）；点按整块 =
 * [DeepLink] `dshdroid://open` 唤出主界面（singleTask 复用实例）。
 * [updateStatus] 由壳在引擎 listen/died 时刷新磁贴文案（best-effort，失败静默）。
 */
class DshWidgetProvider : AppWidgetProvider() {
    companion object {
        private const val TAG = "DshWidget"

        fun updateStatus(context: Context, statusText: String) {
            runCatching {
                val views = RemoteViews(context.packageName, layoutId(context))
                views.setTextViewText(statusViewId(context), statusText)
                val pi = PendingIntent.getActivity(
                    context,
                    0,
                    DeepLink.intent(context, DeepLink.Target(DeepLink.Page.OPEN, null, emptyList())),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                views.setOnClickPendingIntent(openViewId(context), pi)
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(
                    ComponentName(context, DshWidgetProvider::class.java),
                )
                ids.forEach { manager.updateAppWidget(it, views) }
            }.onFailure { Log.w(TAG, "updateStatus failed: ${it.javaClass.simpleName}: ${it.message}") }
        }

        // no-Gradle 管线不产 R 类，名字查 id/string 等价（与 MainActivity splash 口径一致）。
        private fun layoutId(context: Context): Int =
            context.resources.getIdentifier("dsh_widget", "layout", context.packageName)

        private fun statusViewId(context: Context): Int =
            context.resources.getIdentifier("dsh_widget_status", "id", context.packageName)

        private fun openViewId(context: Context): Int =
            context.resources.getIdentifier("dsh_widget_open", "id", context.packageName)

        private fun defaultStatusRes(context: Context): Int =
            context.resources.getIdentifier("dsh_widget_default_status", "string", context.packageName)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateStatus(context, context.getString(defaultStatusRes(context)))
    }
}
