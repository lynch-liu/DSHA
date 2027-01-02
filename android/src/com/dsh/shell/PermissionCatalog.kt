package com.dsh.shell

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * T109 PermissionCatalog（PRD §6.5 FR-PERM 口径，dev 冒烟口径）。
 *
 * 14 项语义与 DSH-Android 对齐（notifications / battery / files / accessibility /
 * notif_access / exact_alarm / dnd / write_settings / location / bg_location /
 * bluetooth / comms / termux / overlay）。每项三态：
 *   - RUNTIME     运行时申请（Activity.requestPermissions，API 23+）
 *   - SETTINGS    受限/特殊设置页（Intent 跳系统页，PRD P-7：文件/精确闹钟/写设置/
 *                 电池/悬浮窗始终是特殊系统页授权）
 *   - ALWAYS_GRANTED 安装时即授予（无需交互，状态恒绿）
 *
 * 状态判定（onResume 重算，FR-PERM-2）：
 *   - RUNTIME     checkSelfPermission 全组授予 = 已授予
 *   - SETTINGS    可判定项按系统 API（电池优化/悬浮窗/精确闹钟/通知策略）；
 *                 纯系统页项（无 API 可查）dev 口径恒 Idle，去授权即跳页
 *   - ALWAYS_GRANTED 恒已授予
 *
 * 永久拒绝（FR-PERM-3）：运行时权限被拒且 shouldShowRequestPermissionRationale
 * 为 false → 判定 permanentlyDenied，按钮变「打开系统设置」。
 *
 * 注：comms 的 dev 映射为 READ_CONTACTS（DSH-Android 通讯录/通话口径）；
 * termux 项为 Termux:API 集成（M2 承接），dev 构建无壳层强制项，
 * 状态 Idle，去授权跳应用详情页（人工确认受限设置口径）。
 *
 * D-11 新增第 15 项 boot_autostart（FR-PERM-7/FR-AUTO-1）：开机自启开关——
 * 用户设置项（ToggleSwitch），不是系统权限；默认关闭，权限页显式开启。
 */

/** t18：title/purpose 存资源键名（object 无 Context 不可用 strKey），展示时按名解析。 */
fun PermissionItem.displayTitle(ctx: Context): String = ctx.strKey(title)
fun PermissionItem.displayPurpose(ctx: Context): String = ctx.strKey(purpose)

enum class PermissionKind { RUNTIME, SETTINGS, ALWAYS_GRANTED, TOGGLE }

data class PermissionItem(
    val id: String,
    val title: String,
    val purpose: String,
    val kind: PermissionKind,
    val runtimePermissions: Array<String> = emptyArray(),
    val settingsAction: String? = null,
    val settingsData: Uri? = null,
    val checkable: Boolean = false,
)

object PermissionCatalog {
    /** 14 项，顺序沿用 t31 机器口径（PRD §6.5 语义清单）。 */
    val all: List<PermissionItem> = listOf(
        PermissionItem(
            id = "notifications",
            title = "dsh_perm_title_notifications",
            purpose = "dsh_perm_purpose_notifications",
            kind = PermissionKind.RUNTIME,
            // P-3：API 31–32 安装后通知默认开启，不弹运行时框；API 33+ 才弹。
            // 字面量而非 Manifest.permission.POST_NOTIFICATIONS：后者在 API 31
            // 设备上类初始化即 NoSuchFieldError（常量 API 33 才进 framework）。
            runtimePermissions = arrayOf("android.permission.POST_NOTIFICATIONS"),
            checkable = true,
        ),
        PermissionItem(
            id = "battery",
            title = "dsh_perm_title_battery",
            purpose = "dsh_perm_purpose_battery",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            settingsData = Uri.parse("package:com.dsh.shell"),
            checkable = true,
        ),
        PermissionItem(
            id = "files",
            title = "dsh_perm_title_files",
            purpose = "dsh_perm_purpose_files",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            settingsData = Uri.parse("package:com.dsh.shell"),
            // t4：回读口径 Environment.isExternalStorageManager()（授权返回后
            // statusOf 按此重算，列表随 onResume/onActivityResult 刷新）。
            checkable = true,
        ),
        PermissionItem(
            id = "accessibility",
            title = "dsh_perm_title_accessibility",
            purpose = "dsh_perm_purpose_accessibility",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS,
            // t4：回读口径 enabled_accessibility_services 含本应用无障碍服务组件。
            checkable = true,
        ),
        PermissionItem(
            id = "notif_access",
            title = "dsh_perm_title_notif_access",
            purpose = "dsh_perm_purpose_notif_access",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
            // t4：回读口径 enabled_notification_listeners 含本应用监听组件。
            checkable = true,
        ),
        PermissionItem(
            id = "exact_alarm",
            title = "dsh_perm_title_exact_alarm",
            purpose = "dsh_perm_purpose_exact_alarm",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            settingsData = Uri.parse("package:com.dsh.shell"),
            checkable = true,
        ),
        PermissionItem(
            id = "dnd",
            title = "dsh_perm_title_dnd",
            purpose = "dsh_perm_purpose_dnd",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.ACCESS_NOTIFICATION_POLICY),
            checkable = true,
        ),
        PermissionItem(
            id = "write_settings",
            title = "dsh_perm_title_write_settings",
            purpose = "dsh_perm_purpose_write_settings",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_MANAGE_WRITE_SETTINGS,
            settingsData = Uri.parse("package:com.dsh.shell"),
            checkable = true,
        ),
        PermissionItem(
            id = "location",
            title = "dsh_perm_title_location",
            purpose = "dsh_perm_purpose_location",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
            checkable = true,
        ),
        PermissionItem(
            id = "bg_location",
            title = "dsh_perm_title_bg_location",
            purpose = "dsh_perm_purpose_bg_location",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            checkable = true,
        ),
        PermissionItem(
            id = "bluetooth",
            title = "dsh_perm_title_bluetooth",
            purpose = "dsh_perm_purpose_bluetooth",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
            ),
            checkable = true,
        ),
        PermissionItem(
            id = "comms",
            title = "dsh_perm_title_comms",
            purpose = "dsh_perm_purpose_comms",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.READ_CONTACTS),
            checkable = true,
        ),
        PermissionItem(
            id = "overlay",
            title = "dsh_perm_title_overlay",
            purpose = "dsh_perm_purpose_overlay",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            settingsData = Uri.parse("package:com.dsh.shell"),
            checkable = true,
        ),
        // D-11 / FR-PERM-7 / FR-AUTO-1：开机自启开关（用户设置项，非系统权限）。
        // 默认关闭；权限页以 Switch 渲染，状态直读 BootAccess。
        PermissionItem(
            id = "boot_autostart",
            title = "dsh_perm_title_boot_autostart",
            purpose = "dsh_perm_purpose_boot_autostart",
            kind = PermissionKind.TOGGLE,
            checkable = true,
        ),
    )

    fun byId(id: String): PermissionItem? = all.firstOrNull { it.id == id }
}

/** Pure JVM-testable helper for Android flattened component matching (short & canonical forms). */
object PermissionMatch {
    fun isComponentEnabled(enabledList: String?, pkg: String, fullClassName: String): Boolean {
        if (enabledList.isNullOrBlank()) return false
        val shortClass = if (fullClassName.startsWith("$pkg.")) {
            fullClassName.removePrefix(pkg)
        } else fullClassName
        val canonical = "$pkg/$fullClassName"
        val compact = "$pkg/$shortClass"
        return enabledList.split(':').any { raw ->
            val entry = raw.trim()
            entry == canonical || entry == compact
        }
    }
}
