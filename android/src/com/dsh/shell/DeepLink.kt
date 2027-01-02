package com.dsh.shell

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * M4 FR-ENTRY（P0/P1/P2）：`dshdroid://` 深链口径。
 *
 * 壳侧统一入口协议（web 侧消费在后续卡对接）：
 *   dshdroid://session/<id>   打开会话页（id = 会话标识；「new」= 新会话）
 *   dshdroid://page/<name>    打开页面（name = 页面名，如 notifications/settings）
 *   dshdroid://settings       打开设置页
 *   dshdroid://permissions    打开原生权限页（D-QA-17 / FR-PERM-4）
 *   dshdroid://engine         打开原生引擎管理页（FR-ENTRY-1）
 *   dshdroid://diagnostics    打开原生自检页（FR-ENTRY-1，别名 doctor）
 *   dshdroid://automation     打开原生自动化规则页
 *   dshdroid://share          分享目标落点（正文在 Intent extra [EXTRA_TEXT]）
 *   dshdroid://open           唤出主界面（悬浮球/磁贴/快捷方式通用落点）
 *
 * 壳把深链翻译成引擎地址的 fragment 查询：
 *   <engineUrl>/#/?dsh=session/<id>
 * WebView 加载该 URL；SPA 路由读取 `?dsh=`（后续 web 卡对接消费，未接时无害）。
 * 分享正文另走 [SharedText] 静态持有 + Intent extra 双通道，避免长文本进 URL。
 */
object DeepLink {
    const val SCHEME = "dshdroid"

    /** 入口 Activity 类名（Manifest 中 ACTION_VIEW/SEND intent-filter 的宿主）。 */
    const val MAIN_ACTIVITY_CLASS = "com.dsh.shell.MainActivity"
    const val EXTRA_TEXT = "dshSharedText"
    const val EXTRA_DEEP_LINK = "dshDeepLink"

    enum class Page { SESSION, PAGE, SETTINGS, PERMISSIONS, ENGINE, DIAGNOSTICS, AUTOMATION, SHARE, OPEN }

    data class Target(
        val page: Page,
        val id: String? = null,
        val rest: List<String> = emptyList(),
    ) {
        /** 交给 WebView 的路由片段（`?dsh=` 的值）：session/<id>、settings… */
        val webQuery: String
            get() = when (page) {
                Page.SESSION -> if (id.isNullOrEmpty()) "session" else "session/$id"
                Page.PAGE -> buildString {
                    append("page")
                    if (!id.isNullOrEmpty()) append('/').append(id)
                    rest.forEach { append('/').append(it) }
                }
                Page.SETTINGS -> "settings"
                Page.PERMISSIONS -> "permissions"
                Page.ENGINE -> "engine"
                Page.DIAGNOSTICS -> "diagnostics"
                Page.AUTOMATION -> "automation"
                Page.SHARE -> "share"
                Page.OPEN -> "open"
            }

        val label: String
            get() = when (page) {
                Page.SESSION -> if (id.isNullOrEmpty()) "session" else "session/$id"
                Page.PAGE -> "page/${(id ?: "") + rest.joinToString("/")}"
                Page.SETTINGS -> "settings"
                Page.PERMISSIONS -> "permissions"
                Page.ENGINE -> "engine"
                Page.DIAGNOSTICS -> "diagnostics"
                Page.AUTOMATION -> "automation"
                Page.SHARE -> "share"
                Page.OPEN -> "open"
            }
    }

    fun isDshLink(uri: Uri?): Boolean = uri?.scheme?.equals(SCHEME, ignoreCase = true) == true

    fun parse(uri: Uri?): Target? {
        if (!isDshLink(uri)) return null
        val link = uri ?: return null
        val host = link.host?.lowercase().orEmpty()
        val segments = link.pathSegments
        return when (host) {
            "session" -> Target(Page.SESSION, segments.firstOrNull(), segments.drop(1))
            "page" -> Target(Page.PAGE, segments.firstOrNull(), segments.drop(1))
            "settings" -> Target(Page.SETTINGS, null, emptyList())
            "permissions" -> Target(Page.PERMISSIONS, segments.firstOrNull() ?: link.getQueryParameter("item"), segments.drop(1))
            "engine" -> Target(Page.ENGINE, null, emptyList())
            "diagnostics", "doctor" -> Target(Page.DIAGNOSTICS, null, emptyList())
            "automation" -> Target(Page.AUTOMATION, null, emptyList())
            "share" -> Target(Page.SHARE, null, emptyList())
            "open" -> Target(Page.OPEN, null, emptyList())
            else -> null // 未知 host：解析失败按无深链处理（不猜）
        }
    }

    /** 从任意 Intent（通知 PendingIntent / 快捷方式 / 外部 VIEW）取深链。 */
    fun fromIntent(intent: Intent?): Target? {
        intent ?: return null
        intent.data?.let { parse(it) }?.let { return it }
        return null
    }

    /** 打开壳的 VIEW Intent（singleTask：复用主界面实例）。 */
    fun intent(context: Context, target: Target, text: String? = null): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("${SCHEME}://${target.label}"))
            .setClassName(context, MAIN_ACTIVITY_CLASS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_DEEP_LINK, target.label)
            .apply { if (text != null) putExtra(EXTRA_TEXT, text) }

    /** 深链 → 引擎地址 URL（`<engineUrl>/#/?dsh=<webQuery>`；已有 fragment 则在其后追加 `&dsh=`，原 fragment 保留）。 */
    fun webUrl(engineUrl: String, target: Target): String {
        val dsh = "dsh=" + Uri.encode(target.webQuery)
        return if (engineUrl.contains('#')) "$engineUrl&$dsh" else "${engineUrl.trimEnd('/')}/#/?$dsh"
    }
}

/**
 * 分享正文的进程内持有（壳 → WebView 后续 JS 桥读取；Intent extra 同内容双通道）。
 * 进程死亡即失效——分享正文不落盘（隐私口径）。
 */
object SharedText {
    @Volatile
    private var held: String? = null

    fun hold(text: String?) {
        held = text
    }

    fun take(): String? = held?.also { held = null }
}
