package com.dsh.shell

import android.content.Context
import android.content.ComponentName
import android.content.pm.PackageManager

/**
 * FR-PERM-7 / FR-AUTO-1（D-11）：开机自启开关（用户设置项，不是系统权限）。
 *
 * 口径：默认关闭。自启 = 开机即拉起引擎 + 前台服务常驻，属于主动暴露面，
 * 必须由用户在权限页显式开启（PRD FR-PERM-7 + D-11 决策）。
 * 存储：SharedPreferences "dsh_boot"，键 autostart（boolean，默认 false）。
 * t4（用户真机验收）：开关状态 = 自启组件注册态——setEnabled 同时把
 * BootReceiver 组件在 PackageManager 里启用/停用（系统级注册与系统设置页
 * 「自启动」口径一致），isEnabled 以 SP 为准（组件态由 setEnabled 同步写入，
 * 不回读 PM，避免组件态被外部改动后与开关脱节）。
 */
object BootAccess {
    private const val PREFS = "dsh_boot"
    private const val KEY = "autostart"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY, enabled).apply()
        // 系统级注册：组件停用后系统不再投递 BOOT_COMPLETED，双保险。
        runCatching {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, BootReceiver::class.java),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
