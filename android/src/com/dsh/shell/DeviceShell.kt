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

    /** 双通道都不可用时的原因（Shizuku 卡片文案）。 */
    fun reason(): String {
        val adb = LocalAdb.state()
        return if (adb is LocalAdb.LocalAdbState.NotPaired || adb is LocalAdb.LocalAdbState.Unsupported)
            ShellAccess.state().reason
        else
            ShellAccess.state().reason + "; and " + adb.label
    }
}
