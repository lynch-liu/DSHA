package com.dsh.shell

import android.content.Context
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.util.Log

/**
 * M4 FR-ENTRY（P2）：桌面快捷方式。
 *
 * 静态快捷方式：res/xml/shortcuts.xml（Manifest meta-data android.app.shortcuts）声明
 * 「打开 DSHA / 新会话 / 设置」三条，全部走 [DeepLink] 深链口径。
 * 动态快捷方式：[reportDynamic] 按当前状态上报（打开 + 设置常驻，会话入口在引擎
 * 就绪后追加）；[pin] 请求系统「添加快捷方式」面板（API 26+，minSdk 34 直用）。
 */
object Shortcuts {
    private const val TAG = "ShellShortcuts"

    data class Item(
        val id: String,
        val shortLabel: String,
        val longLabel: String,
        val target: DeepLink.Target,
    )

    /** 常驻动态快捷方式（文案走 string 资源，名字查 id——no-Gradle 管线不产 R 类）。 */
    private fun always(context: Context): List<Item> = listOf(
        Item(
            "open",
            context.getString(str(context, "dsh_shortcut_open")),
            context.getString(str(context, "dsh_shortcut_open_long")),
            DeepLink.Target(DeepLink.Page.OPEN, null, emptyList()),
        ),
        Item(
            "settings",
            context.getString(str(context, "dsh_shortcut_settings")),
            context.getString(str(context, "dsh_shortcut_settings_long")),
            DeepLink.Target(DeepLink.Page.SETTINGS, null, emptyList()),
        ),
    )

    /** 引擎就绪后追加（会话入口）。 */
    private fun sessionEntry(context: Context): Item = Item(
        "new-session",
        context.getString(str(context, "dsh_shortcut_new_session")),
        context.getString(str(context, "dsh_shortcut_new_session_long")),
        DeepLink.Target(DeepLink.Page.SESSION, "new", emptyList()),
    )

    fun reportDynamic(context: Context, withSession: Boolean = false) {
        runCatching {
            val manager: ShortcutManager =
                context.getSystemService(Context.SHORTCUT_SERVICE) as ShortcutManager
            val items = if (withSession) always(context) + sessionEntry(context) else always(context)
            val infos = items.map { item ->
                ShortcutInfo.Builder(context, item.id)
                    .setShortLabel(item.shortLabel)
                    .setLongLabel(item.longLabel)
                    .setIcon(Icon.createWithResource(context, android.R.drawable.ic_menu_help))
                    .setIntent(DeepLink.intent(context, item.target))
                    .build()
            }
            manager.setDynamicShortcuts(infos)
            Log.i(TAG, "dynamic shortcuts reported: ${infos.size} (withSession=$withSession)")
        }.onFailure { Log.w(TAG, "reportDynamic failed: ${it.javaClass.simpleName}: ${it.message}") }
    }

    /** 请求系统添加快捷方式面板（launcher 弹「添加快捷方式」）。 */
    fun pin(context: Context, item: Item? = null) {
        runCatching {
            val manager: ShortcutManager =
                context.getSystemService(Context.SHORTCUT_SERVICE) as ShortcutManager
            val source = item ?: always(context).first()
            val info = ShortcutInfo.Builder(context, source.id)
                .setShortLabel(source.shortLabel)
                .setLongLabel(source.longLabel)
                .setIcon(Icon.createWithResource(context, android.R.drawable.ic_menu_help))
                .setIntent(DeepLink.intent(context, source.target))
                .build()
            manager.requestPinShortcut(info, null)
            Log.i(TAG, "pin shortcut requested: ${source.id}")
        }.onFailure { Log.w(TAG, "pin failed: ${it.javaClass.simpleName}: ${it.message}") }
    }

    private fun str(context: Context, name: String): Int =
        context.resources.getIdentifier(name, "string", context.packageName)
}
