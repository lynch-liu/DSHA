package com.dsh.shell

import com.dsh.aidl.IShellService

/**
 * FR-SHK-4 (PRD 6.6) · Shizuku user-service 实现：exec（/system/bin/sh -c）+ 轻量
 * 文件操作。移植自 DSH-Android core/platform/ShellUserService.kt（Apache-2.0）。
 * binder-only 能力（后台截屏、ShellFiles）只能经此通道（via=Shizuku）。
 *
 * Shizuku 的 user service 不是 Android Service：Shizuku 在 shell uid 的进程里直接反射
 * 实例化本类，并要求实例本身就是 IBinder。因此必须继承 IShellService.Stub；改成
 * Service + onBind 会让 ShizukuServiceStarter 抛
 * "ShellUserService cannot be cast to android.os.IBinder"（API37 真机实证）。
 */
class ShellUserService : IShellService.Stub() {
    override fun exec(command: String, timeoutMs: Long): String =
        ShellIdentity.runShell(command, timeoutMs)
}
