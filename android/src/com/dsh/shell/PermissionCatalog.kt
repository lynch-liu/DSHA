package com.dsh.shell

import android.Manifest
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
            title = "通知",
            purpose = "引擎就绪/安装/升级通知通道（前台服务常驻通知）",
            kind = PermissionKind.RUNTIME,
            // P-3：API 31–32 安装后通知默认开启，不弹运行时框；API 33+ 才弹。
            // 字面量而非 Manifest.permission.POST_NOTIFICATIONS：后者在 API 31
            // 设备上类初始化即 NoSuchFieldError（常量 API 33 才进 framework）。
            runtimePermissions = arrayOf("android.permission.POST_NOTIFICATIONS"),
            checkable = true,
        ),
        PermissionItem(
            id = "battery",
            title = "电池优化豁免",
            purpose = "避免系统杀引擎进程（保活引导，M2 承接）",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            settingsData = Uri.parse("package:com.dsh.shell"),
            checkable = true,
        ),
        PermissionItem(
            id = "files",
            title = "所有文件访问",
            purpose = "引擎载荷目录读写（assets engine.zip 解包）",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            settingsData = Uri.parse("package:com.dsh.shell"),
        ),
        PermissionItem(
            id = "accessibility",
            title = "无障碍",
            purpose = "受限设置：自动化与键注入增强（M2 Shizuku 增强项前置）",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_ACCESSIBILITY_SETTINGS,
        ),
        PermissionItem(
            id = "notif_access",
            title = "通知使用权",
            purpose = "受限设置：读取其他应用通知内容（通知镜像/自动化触发）",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS,
        ),
        PermissionItem(
            id = "exact_alarm",
            title = "精确闹钟",
            purpose = "自动化定时触发（FR-AUTO-1，API 31+ 特殊访问授权）",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            settingsData = Uri.parse("package:com.dsh.shell"),
            checkable = true,
        ),
        PermissionItem(
            id = "dnd",
            title = "勿扰访问",
            purpose = "自动化条件读取免打扰状态",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.ACCESS_NOTIFICATION_POLICY),
            checkable = true,
        ),
        PermissionItem(
            id = "write_settings",
            title = "修改系统设置",
            purpose = "写入系统设置项（自动化开关）",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.WRITE_SETTINGS),
            settingsAction = Settings.ACTION_MANAGE_WRITE_SETTINGS,
            settingsData = Uri.parse("package:com.dsh.shell"),
        ),
        PermissionItem(
            id = "location",
            title = "位置信息",
            purpose = "自动化地理围栏条件（使用时允许）",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
            checkable = true,
        ),
        PermissionItem(
            id = "bg_location",
            title = "后台位置",
            purpose = "自动化地理围栏条件（所有时间允许；须先授予位置）",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            checkable = true,
        ),
        PermissionItem(
            id = "bluetooth",
            title = "蓝牙",
            purpose = "蓝牙触发条件（扫描/连接，API 31+ 运行时）",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
            ),
            checkable = true,
        ),
        PermissionItem(
            id = "comms",
            title = "通讯录",
            purpose = "自动化条件读取联系人（DSH-Android comms 口径）",
            kind = PermissionKind.RUNTIME,
            runtimePermissions = arrayOf(Manifest.permission.READ_CONTACTS),
            checkable = true,
        ),
        PermissionItem(
            id = "termux",
            title = "Termux 集成",
            purpose = "Termux:API 桥接（M2 承接；dev 构建无强制项）",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            settingsData = Uri.parse("package:com.dsh.shell"),
        ),
        PermissionItem(
            id = "overlay",
            title = "悬浮窗",
            purpose = "悬浮控制入口（受限设置）",
            kind = PermissionKind.SETTINGS,
            settingsAction = Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            settingsData = Uri.parse("package:com.dsh.shell"),
            checkable = true,
        ),
        // D-11 / FR-PERM-7 / FR-AUTO-1：开机自启开关（用户设置项，非系统权限）。
        // 默认关闭；权限页以 Switch 渲染，状态直读 BootAccess。
        PermissionItem(
            id = "boot_autostart",
            title = "开机自启",
            purpose = "开机后自动启动引擎（前台服务常驻）；默认关闭，开启后重启手机即自动拉起",
            kind = PermissionKind.TOGGLE,
            checkable = true,
        ),
    )

    fun byId(id: String): PermissionItem? = all.firstOrNull { it.id == id }
}
