package com.dsh.shell

/**
 * FR-SHK-4 (PRD 6.6) · DeviceShell 统一入口：Shizuku 优先，不可用/未授权时降级 ADB
 * （无线调试自连接），两者皆无抛 [ShellUnavailableException]（触发 Shizuku 卡片，FR-SHK-5）。
 * 移植自 DSH-Android core/platform/DeviceShell.kt（Apache-2.0）。
 */
object DeviceShell {
    /** 通道就绪：Shizuku 或 ADB 任一可用。 */
    val readyFlow: Boolean get() = ShizukuShell.ready() || LocalAdb.state().ready

    /** 当前通道标签："Shizuku" / "ADB" / null（未就绪）。 */
    fun channel(): String? {
        if (ShizukuShell.ready()) return "Shizuku"
        if (LocalAdb.ensureConnected()) return "ADB"
        return null
    }

    /** 执行命令；binder-only 能力经 Shizuku，via= 标签随结果返回。 */
    fun exec(command: String, timeoutMs: Long): ShellResult {
        return when (channel()) {
            "Shizuku" -> ShizukuShell.exec(command, timeoutMs)
            "ADB" -> LocalAdb.exec(command, timeoutMs)
            else -> throw ShellUnavailableException(ShellAccess.state())
        }
    }

    // ---- FR-CAP-4 display 操作统一入口（通道选择同 [exec]） ----

    /** am start --display：把活动启动到指定屏。 */
    fun launchOnDisplay(displayId: Int, component: String? = null, extraArgs: String? = null, timeoutMs: Long = 10_000): ShellResult =
        when (channel()) {
            "Shizuku" -> ShizukuShell.launchOnDisplay(displayId, component, extraArgs, timeoutMs)
            "ADB" -> LocalAdb.launchOnDisplay(displayId, component, extraArgs, timeoutMs)
            else -> throw ShellUnavailableException(ShellAccess.state())
        }

    /** dumpsys display → display id（解析不到 null，调用方降级）。 */
    fun resolveDisplayId(uniqueIdContains: String? = null): Int? = when (channel()) {
        "Shizuku" -> ShizukuShell.resolveDisplayId(uniqueIdContains)
        "ADB" -> LocalAdb.resolveDisplayId(uniqueIdContains)
        else -> null
    }

    /** muting：静音 [pkg]（原模式记入台账）。 */
    fun muteAudio(pkg: String, user: Int = 0): ShellResult = when (channel()) {
        "Shizuku" -> ShizukuShell.muteAudio(pkg, user)
        "ADB" -> LocalAdb.muteAudio(pkg, user)
        else -> throw ShellUnavailableException(ShellAccess.state())
    }

    /** 取消 muting：恢复原模式（无记录按 allow）。 */
    fun unmuteAudio(pkg: String, user: Int = 0): ShellResult = when (channel()) {
        "Shizuku" -> ShizukuShell.unmuteAudio(pkg, user)
        "ADB" -> LocalAdb.unmuteAudio(pkg, user)
        else -> throw ShellUnavailableException(ShellAccess.state())
    }

    /** 释放：停掉 [pkg] 在后台屏上的活动。 */
    fun releaseDisplay(pkg: String): ShellResult = when (channel()) {
        "Shizuku" -> ShizukuShell.releaseDisplay(pkg)
        "ADB" -> LocalAdb.releaseDisplay(pkg)
        else -> throw ShellUnavailableException(ShellAccess.state())
    }

    /** 台账里还静音着的 App（进程重启后恢复用）。 */
    fun mutedPackages(): List<String> = when (channel()) {
        "Shizuku" -> ShizukuShell.mutedPackages()
        "ADB" -> LocalAdb.mutedPackages()
        else -> emptyList()
    }

    /** 还声音：逐条恢复台账。 */
    fun restoreAudio(): ShellResult = when (channel()) {
        "Shizuku" -> ShizukuShell.restoreAudio()
        "ADB" -> LocalAdb.restoreAudio()
        else -> ShellResult(-1, "", "") 
    }

    /** 双通道都不可用时的原因（Shizuku 卡片文案）。 */
    fun reason(): String {
        val adb = LocalAdb.state()
        return if (adb is LocalAdb.LocalAdbState.NotPaired || adb is LocalAdb.LocalAdbState.Unsupported)
            ShellAccess.state().reason
        else
            ShellAccess.state().reason + "; and " + adb.label
    }
}
