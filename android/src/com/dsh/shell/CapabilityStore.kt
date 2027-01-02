package com.dsh.shell

import android.content.Context

/**
 * 手机能力五组开关（壳 UI 2.0 · 设置页「手机能力」页）。
 *
 * 存储：SharedPreferences（文件 capability_groups），五个组键，默认全开
 * （PRD §手机能力页：五组开关默认全开；用户主动关闭某组后 dispatch 门禁才生效）。
 *
 * 门禁消费点：CapabilityTools.dispatch ——任何工具执行前查 groupOf(tool)，
 * 组关 → ToolResult.ok=false + error.code=capability_disabled（message 明确指出
 * 哪个组关着、去哪开）。五组之外的既有工具（clipboard_get / contacts_* /
 * adb_shell / shizuku_* / adb_pair）不受本门禁约束：它们各自已有权限/配对检查，
 * 不在本页五组口径内（spec「手机能力页五组」）。
 *
 * 与 CapabilityHub.kt 的 tool 描述符一一对应：files 组 = file_read/file_list/file_write，
 * apps 组 = app_list/app_launch，screen 组 = screen_read/screen_tap，
 * system 组 = device_status/setting_get，notifications 组 =
 * notification_list/notification_dismiss/notification_reply。
 */
object CapabilityStore {
    private const val PREFS = "capability_groups"

    /** 五组规范键（设置页顺序；与 spec「手机能力页五组」一致）。 */
    val GROUP_ORDER = listOf("files", "apps", "screen", "system", "notifications")

    /** 组的展示名（设置页 t2 直接复用）。 */
    val GROUP_DISPLAY = mapOf(
        "files" to "文件",
        "apps" to "应用",
        "screen" to "屏幕操作",
        "system" to "系统设置",
        "notifications" to "通知",
    )

    /** 组的说明（设置页开关副文案）。 */
    val GROUP_HINT = mapOf(
        "files" to "文件读写工具",
        "apps" to "应用列表与启动",
        "screen" to "屏幕读取与点击",
        "system" to "设备状态与设置读取",
        "notifications" to "通知列表、清除与回复",
    )

    private fun requireGroup(group: String): String {
        require(group in GROUP_ORDER) { "unknown capability group: $group" }
        return group
    }

    /** tool → 五组之一；不在五组内的工具返回 null（不受门禁）。 */
    fun groupOf(tool: String): String? = when (tool) {
        "file_read", "file_list", "file_write" -> "files"
        "app_list", "app_launch" -> "apps"
        "screen_read", "screen_tap" -> "screen"
        "device_status", "setting_get" -> "system"
        "notification_list", "notification_dismiss", "notification_reply" -> "notifications"
        else -> null
    }

    /** 该组当前开关状态；缺省（从未写入）= true（默认全开）。 */
    fun isEnabled(context: Context, group: String): Boolean {
        requireGroup(group)
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(group, true)
    }

    /** 写入开关（apply 异步落盘；设置页即时生效，门禁下次 dispatch 即读到）。 */
    fun setEnabled(context: Context, group: String, enabled: Boolean) {
        requireGroup(group)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(group, enabled)
            .apply()
    }

    /** 按 GROUP_ORDER 的全量快照（缺省 = 全开）。设置页读一次即得五组状态。 */
    fun snapshot(context: Context): Map<String, Boolean> =
        GROUP_ORDER.associateWith { isEnabled(context, it) }

    /** 组内工具清单（设置页分组文案用）。 */
    fun toolsOf(group: String): List<String> {
        requireGroup(group)
        val out = ArrayList<String>()
        for (tool in ALL_TOOLS) {
            if (groupOf(tool) == group) out.add(tool)
        }
        return out
    }

    /** 全部受门禁约束的工具（五组并集；供测试与设置页文案）。 */
    val ALL_TOOLS = listOf(
        "file_read", "file_list", "file_write",
        "app_list", "app_launch",
        "screen_read", "screen_tap",
        "device_status", "setting_get",
        "notification_list", "notification_dismiss", "notification_reply",
    )

    /** 便捷门禁查询：tool 所属组开着返回 true；无所属组（不受门禁）恒 true。 */
    fun isEnabledForTool(context: Context, tool: String): Boolean {
        val group = groupOf(tool) ?: return true
        return isEnabled(context, group)
    }
}
