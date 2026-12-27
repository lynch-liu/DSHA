package com.dsh.shell

import android.content.Context
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.Collections

/**
 * D-11 ② 局域网访问设置。
 *
 * 安全口径（SECURITY.md「局域网暴露面」控制行，四条件缺一不可）：
 *  - 默认关（KEY_ENABLED 缺省 false）；
 *  - 开启必须选定一个局域网 IP（KEY_HOST，白名单只加该 IP，不开通配）；
 *  - token 强制：对外 URL 一律带 token（entryUrl 本身含 token，UI 原样展示）；
 *  - 关闭即回退全回环（引擎重启后 --host 127.0.0.1、无 --trusted-host）。
 *
 * 引擎重启语义：host/trustedHost 在引擎启动时读取本设置 ⇒ 开关变化需重启
 * 引擎生效（UI 文案明示；MainActivity.restartEngine() 负责）。
 */
object LanAccess {
    private const val PREFS = "lan_access"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_HOST = "host"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    /** LAN 开启时的绑定 IP；未开启返回回环字面量（引擎 argv 用）。 */
    fun getHost(context: Context): String =
        getSharedPrefs(context).getString(KEY_HOST, "") ?: "127.0.0.1"

    fun setEnabled(context: Context, enabled: Boolean, host: String) {
        getSharedPrefs(context).edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putString(KEY_HOST, host)
            .apply()
    }

    private fun getSharedPrefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 本机 IPv4 局域网地址（非回环），供 UI 选择；枚举失败返回空表。 */
    fun enumerateLanIps(): List<String> {
        val out = ArrayList<String>()
        runCatching {
            for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp || nif.isLoopback) continue
                for (a in nif.interfaceAddresses) {
                    val ina = a.address
                    if (ina is Inet4Address && !ina.isLoopbackAddress) {
                        ina.hostAddress?.let { out.add(it) }
                    }
                }
            }
        }
        return out.distinct().sorted()
    }

    /**
     * 对外访问 URL：把 entryUrl（回环形态 http://127.0.0.1:port/?token=…）
     * 的 host 部分换成所选局域网 IP；LAN 未开启或 entryUrl 为空时返回 null。
     */
    fun lanUrl(entryUrl: String?, host: String): String? {
        if (!entryUrl.isNullOrBlank() && host != "127.0.0.1") {
            return entryUrl.replaceFirst("//127.0.0.1:", "//$host:")
        }
        return null
    }
}
