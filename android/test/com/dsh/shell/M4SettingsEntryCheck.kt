package com.dsh.shell

/**
 * t17 FR-SET-4（M4）主机侧 harness：WebView 内深链导航拦截口径。
 *
 * 覆盖：① `dshdroid://` scheme 判定（isDshLink：dshdroid 命中、http/https/空拒绝）；
 *     ② settings 深链解析落 [DeepLink.Page.SETTINGS]（MainActivity
 *     shouldOverrideUrlLoading → enterDeepLink 的 SETTINGS 分支路由到原生
 *     SettingsActivity，t13 落点）；③ 区块插件声明的深链字面量
 *     （js/packages/plugin-android-settings/client/client.js 的 DEEP_LINK）与
 *     壳口径一致（同 scheme + host settings）——主机侧一致性守卫。
 * 真机面（WebView 内点按钮跳原生设置页）由 qa 照 M4-SETTINGS-ENTRY 演练步骤验收。
 */
object M4SettingsEntryCheck {
    private var passed = 0
    private var failed = 0

    private fun check(name: String, condition: Boolean) {
        if (condition) {
            passed++
            println("PASS: $name")
        } else {
            failed++
            println("FAIL: $name")
        }
    }

    private fun eq(actual: Any?, expected: Any?, name: String) {
        check("$name (got='$actual' want='$expected')", actual == expected)
    }

    fun main() {
        // ---- isDshLink：scheme 判定（与 MainActivity.shouldOverrideUrlLoading 同口径） ----
        check("isDshLink dshdroid://settings", DeepLink.isDshLink(android.net.Uri.parse("dshdroid://settings")))
        check("isDshLink dshdroid uppercase scheme", DeepLink.isDshLink(android.net.Uri.parse("DSHDROID://settings")))
        check("isDshLink http rejected", !DeepLink.isDshLink(android.net.Uri.parse("http://127.0.0.1:8080/")))
        check("isDshLink https rejected", !DeepLink.isDshLink(android.net.Uri.parse("https://platform.deepseek.com/")))
        check("isDshLink null rejected", !DeepLink.isDshLink(null))

        // ---- settings 深链：WebView 拦截后的路由落点 ----
        val target = DeepLink.parse(android.net.Uri.parse("dshdroid://settings"))
        check("parse dshdroid://settings -> Target", target != null)
        eq(target?.page, DeepLink.Page.SETTINGS, "web deep link routes to native settings page")
        // MainActivity.shouldOverrideUrlLoading 的分支条件：命中深链 + SETTINGS 页
        // → startActivity(SettingsActivity)。这里锁死路由契约的输入面。
        check(
            "web navigation intercept condition (isDshLink && page==SETTINGS)",
            DeepLink.isDshLink(android.net.Uri.parse("dshdroid://settings")) &&
                DeepLink.parse(android.net.Uri.parse("dshdroid://settings"))?.page == DeepLink.Page.SETTINGS,
        )

        // ---- 区块插件深链字面量与壳口径一致（client.js DEEP_LINK 守卫） ----
        eq(DeepLink.SCHEME, "dshdroid", "plugin deep link scheme matches shell scheme")
        eq(
            DeepLink.parse(android.net.Uri.parse("dshdroid://settings"))?.label,
            "settings",
            "plugin deep link label resolves",
        )

        println("M4SettingsEntryCheck: passed=$passed failed=$failed")
        if (failed > 0) System.exit(1)
    }
}

fun main(args: Array<String>) = M4SettingsEntryCheck.main()
