package com.dsh.shell

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.dsh.aidl.IShellService
import java.io.File

/**
 * FR-SHK-4 (PRD 6.6) · Shizuku user-service 实现：exec（/system/bin/sh -c）+ 轻量
 * 文件操作。移植自 DSH-Android core/platform/ShellUserService.kt（Apache-2.0）。
 * binder-only 能力（后台截屏、ShellFiles）只能经此通道（via=Shizuku）。
 */
class ShellUserService : Service() {
    override fun onBind(intent: Intent?): IBinder? {
        val identity = ShellIdentity.get() ?: return null
        return binder(identity) as IBinder
    }

    private fun binder(identity: ShellIdentity): IShellService {
        return object : IShellService.Stub() {
            override fun exec(command: String, timeoutMs: Long): String {
                return identity.runShell(command, timeoutMs)
            }
        }
    }
}
