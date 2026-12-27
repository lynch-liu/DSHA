package com.dsh.shell

import android.content.Context

/**
 * FR-PERM-7 / FR-AUTO-1（D-11）：开机自启开关（用户设置项，不是系统权限）。
 *
 * 口径：默认关闭。自启 = 开机即拉起引擎 + 前台服务常驻，属于主动暴露面，
 * 必须由用户在权限页显式开启（PRD FR-PERM-7 + D-11 决策）。
 * 存储：SharedPreferences "dsh_boot"，键 autostart（boolean，默认 false）。
 */
object BootAccess {
    private const val PREFS = "dsh_boot"
    private const val KEY = "autostart"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY, enabled).apply()
    }
}
