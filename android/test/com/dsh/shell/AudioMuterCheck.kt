package com.dsh.shell

import java.io.File

/**
 * FR-CAP-4 · M2b-plus t1 · AudioMuter shell service 接线 JVM 自检：
 * realAudioMuter 经 DeviceShell.exec 执行 DisplayOps appops 命令 + MuteLedger 回灌恢复。
 * 注入 fake exec 验证命令序列与 honest 降级。无 Android 运行时依赖。
 * 运行：kotlinc -cp classpath-combined.jar -d out (srcs + 本文件) && java -cp out;combined;stdlib AudioMuterCheckKt
 */
object AudioMuterCheck {
    private var failures = 0

    private fun check(name: String, cond: Boolean) {
        if (cond) println("PASS $name")
        else { failures++; println("FAIL $name") }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val tmp = File(System.getProperty("java.io.tmpdir"), "dsh_muter_check_ledger")
        tmp.delete()

        // ---- ready 路径：命令序列 mute=[get, set ignore], unmute=[set allow] ----
        var cmds: MutableList<String> = mutableListOf()
        BackgroundScreen.muterExec = { cmd, _ ->
            cmds.add(cmd)
            if (cmd.contains("get ")) ShellResult(0, "  PLAY_AUDIO: allow; time=1", "Shizuku")
            else ShellResult(0, "", "Shizuku")
        }
        BackgroundScreen.muterShellReady = { true }
        BackgroundScreen.muterLedgerFile = tmp

        var muter = BackgroundScreen.realAudioMuter()
        cmds.clear()
        val muted = muter.mute("com.example")
        check("mute: returns true when shell ready", muted)
        check("mute: command sequence [get, set ignore]",
            cmds == listOf(
                "appops get --user 0 com.example PLAY_AUDIO",
                "appops set --user 0 com.example PLAY_AUDIO ignore",
            ))

        cmds.clear()
        muter.unmute("com.example")
        check("unmute: command set allow (default -> allow)",
            cmds == listOf("appops set --user 0 com.example PLAY_AUDIO allow"))

        // ---- 原模式 ignore：unmute 回灌 ignore ----
        BackgroundScreen.muterExec = { cmd, _ ->
            cmds.add(cmd)
            if (cmd.contains("get ")) ShellResult(0, "  PLAY_AUDIO: ignore; time=1", "Shizuku")
            else ShellResult(0, "", "Shizuku")
        }
        muter = BackgroundScreen.realAudioMuter()
        cmds.clear()
        muter.mute("com.example")
        cmds.clear()
        muter.unmute("com.example")
        check("unmute: restores original ignore",
            cmds == listOf("appops set --user 0 com.example PLAY_AUDIO ignore"))

        // ---- 未就绪：honest 降级，mute=false，无命令 ----
        BackgroundScreen.muterShellReady = { false }
        muter = BackgroundScreen.realAudioMuter()
        cmds.clear()
        val degraded = muter.mute("com.example")
        check("unready: mute returns false (honest degrade)", !degraded)
        check("unready: no commands executed", cmds.isEmpty())
        muter.unmute("com.example")
        check("unready: unmute is no-op, no commands", cmds.isEmpty())

        // ---- exec 失败：honest 降级 ----
        BackgroundScreen.muterShellReady = { true }
        BackgroundScreen.muterExec = { _, _ -> null }
        muter = BackgroundScreen.realAudioMuter()
        check("exec fail: mute returns false", !muter.mute("com.example"))

        // ---- get 失败：默认 default -> allow 回灌 ----
        BackgroundScreen.muterExec = { cmd, _ ->
            cmds.add(cmd)
            if (cmd.contains("get ")) ShellResult(1, "boom", "Shizuku")
            else ShellResult(0, "", "Shizuku")
        }
        muter = BackgroundScreen.realAudioMuter()
        cmds.clear()
        muter.mute("com.example")
        cmds.clear()
        muter.unmute("com.example")
        check("get fail: unmute falls back to allow",
            cmds == listOf("appops set --user 0 com.example PLAY_AUDIO allow"))

        // ---- 清理 seam ----
        BackgroundScreen.muterExec = null
        BackgroundScreen.muterShellReady = null
        BackgroundScreen.muterLedgerFile = null
        tmp.delete()

        if (failures > 0) {
            println("FR-CAP-4 audio muter check: $failures FAILURE(S)")
            System.exit(1)
        }
        println("FR-CAP-4 audio muter check: ALL PASS")
    }
}
