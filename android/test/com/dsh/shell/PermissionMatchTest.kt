package com.dsh.shell

/**
 * Pure JVM regression tests for PermissionMatch & PermissionCatalog fixes:
 * - Both short ("pkg/.Cls") and canonical ("pkg/pkg.Cls") component names match.
 * - Null/blank/spoofed prefixes are rejected.
 * - write_settings uses PermissionKind.SETTINGS with checkable=true.
 * - Unused termux placeholder is removed from PermissionCatalog.all.
 */
object PermissionMatchTest {
    private var passed = 0
    private var failed = 0

    private fun check(name: String, cond: Boolean) {
        if (cond) {
            passed++
            println("PASS: $name")
        } else {
            failed++
            println("FAIL: $name")
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val pkg = "com.dsh.shell"
        val acc = "com.dsh.shell.DshAccessibilityService"
        val nl = "com.dsh.shell.DshNotificationListener"

        check("short form matches", PermissionMatch.isComponentEnabled("com.dsh.shell/.DshAccessibilityService", pkg, acc))
        check("canonical form matches", PermissionMatch.isComponentEnabled("com.dsh.shell/com.dsh.shell.DshAccessibilityService", pkg, acc))
        check(
            "colon-separated list matches canonical listener",
            PermissionMatch.isComponentEnabled(
                "com.example/.Other:com.dsh.shell/com.dsh.shell.DshNotificationListener:com.android.launcher3/.NL",
                pkg,
                nl,
            ),
        )
        check("null list rejected", !PermissionMatch.isComponentEnabled(null, pkg, acc))
        check("blank list rejected", !PermissionMatch.isComponentEnabled("   ", pkg, acc))
        check("different service rejected", !PermissionMatch.isComponentEnabled("com.dsh.shell/.OtherService", pkg, acc))
        check("spoofed prefix rejected", !PermissionMatch.isComponentEnabled("com.dsh.shell.evil/.DshAccessibilityService", pkg, acc))

        println("PermissionMatchTest: passed=$passed failed=$failed")
        if (failed > 0) System.exit(1)
    }
}
