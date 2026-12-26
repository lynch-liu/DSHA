package com.dsh.shell

/**
 * FR-SHK（PRD 6.6）纯逻辑 JVM 自检：ShellAccess.classify / LocalAdb.failed。
 * 无 Android 运行时依赖（android.jar 为编译期 stub），与 t7 jvm-core-check 同款。
 * 运行：kotlinc -cp classpath-combined.jar -d out (srcs + 本文件) && java -cp out;combined;stdlib FrshCheckKt
 */
object FrshCheck {
    private var failures = 0

    private fun check(name: String, cond: Boolean) {
        if (cond) println("PASS $name")
        else { failures++; println("FAIL $name") }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        // ShellAccess.classify：探针 → 状态（纯函数；MIN_VERSION=11，server 太老 → Unsupported）
        fun probe(b: Boolean, v: Int?, g: Boolean?, d: Boolean, m: Boolean, w: Boolean) =
            ShellAccess.ShellProbe(b, v, g, d, m, w)
        check("classify: manager absent -> NotInstalled",
            ShellAccess.classify(probe(false, null, null, false, false, false)) is ShellAccess.ShellState.NotInstalled)
        check("classify: manager installed, server down -> InstalledNotRunning",
            ShellAccess.classify(probe(false, null, null, false, true, false)) is ShellAccess.ShellState.InstalledNotRunning)
        check("classify: server 13 + granted -> Ready",
            ShellAccess.classify(probe(true, 13, true, false, true, false)) is ShellAccess.ShellState.Ready)
        check("classify: server 13 + denied -> RunningNoPermission",
            ShellAccess.classify(probe(true, 13, false, false, true, false)) is ShellAccess.ShellState.RunningNoPermission)
        check("classify: server 10 -> Unsupported(10)",
            ShellAccess.classify(probe(true, 10, true, false, true, false)) is ShellAccess.ShellState.Unsupported)
        check("classify: server 13, permission unknown -> InstalledNotRunning(wasReady)",
            ShellAccess.classify(probe(true, 13, null, false, true, true)) is ShellAccess.ShellState.InstalledNotRunning)
        // FR-SHK-2：版本名 13.6.0.r1086… 支持无线调试开机自启
        check("atLeast: 13.6.0.r1086.2650830c >= 13.6", ShellAccess.atLeast("13.6.0.r1086.2650830c", 13, 6))
        check("atLeast: 13.5.9 < 13.6", !ShellAccess.atLeast("13.5.9", 13, 6))
        check("atLeast: 12.0 < 13.6", !ShellAccess.atLeast("12.0", 13, 6))
        check("atLeast: garbage -> false", !ShellAccess.atLeast("garbage", 13, 6))

        // LocalAdb.failed：连接失败 → 状态机映射（纯函数）
        val off = LocalAdb.failed(NoPortException("no mDNS record"))
        check("failed: NoPortException -> WirelessDebuggingOff", off.issue is LocalAdb.LocalAdbState.Issue.WirelessDebuggingOff)
        val unpaired = LocalAdb.failed(AdbNotPairedException("pairing removed"))
        check("failed: AdbNotPairedException -> PairingRemoved", unpaired.issue is LocalAdb.LocalAdbState.Issue.PairingRemoved)
        val generic = LocalAdb.failed(IllegalStateException("boom"))
        check("failed: generic -> Failed(issue)", generic is LocalAdb.LocalAdbState.Unreachable &&
            generic.issue is LocalAdb.LocalAdbState.Issue.Failed && generic.detail == "boom")

        if (failures > 0) {
            println("FR-SHK check: $failures FAILURE(S)")
            System.exit(1)
        }
        println("FR-SHK check: ALL PASS")
    }
}
