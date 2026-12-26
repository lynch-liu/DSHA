package com.dsh.shell

import java.io.File

/**
 * FR-CAP-4 · M2b t5 · display 操作 + exec 解析 JVM 自检：parseExecResult / DisplayOps / MuteLedger。
 * 无 Android 运行时依赖（android.jar 为编译期 stub），与 FrshCheck 同款。
 * 运行：kotlinc -cp classpath-combined.jar -d out (srcs + 本文件) && java -cp out;combined;stdlib DisplayCheckKt
 */
object DisplayCheck {
    private var failures = 0

    private fun check(name: String, cond: Boolean) {
        if (cond) println("PASS $name")
        else { failures++; println("FAIL $name") }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        // ---- parseExecResult：exec 线上格式 "exitCode<NL>output" ----
        check("exec: null -> (-1, empty)", parseExecResult(null).code == -1 && parseExecResult(null).output == "")
        check("exec: empty -> (-1, empty)", parseExecResult("").code == -1 && parseExecResult("").output == "")
        check("exec: 0+out -> (0, out)", parseExecResult("0\nhello").code == 0 && parseExecResult("0\nhello").output == "hello")
        check("exec: 42+nl -> (42, empty)", parseExecResult("42\n").code == 42 && parseExecResult("42\n").output == "")
        check("exec: bare 42 -> (42, empty)", parseExecResult("42").code == 42 && parseExecResult("42").output == "")
        check("exec: garbage -> (-1, garbage)", parseExecResult("garbage").code == -1 && parseExecResult("garbage").output == "garbage")
        check("exec: non-numeric head -> (-1, body)", parseExecResult("abc\ndef").code == -1 && parseExecResult("abc\ndef").output == "def")
        check("exec: output capped at EXEC_OUTPUT_CAP", parseExecResult("0\n" + "x".repeat(EXEC_OUTPUT_CAP + 100)).output.length == EXEC_OUTPUT_CAP)
        check("exec: via label", parseExecResult("0\nx", "ADB").via == "ADB")

        // ---- DisplayOps：命令构造 ----
        check("cmd: launch w/ component", DisplayOps.launchCommand(0, "com.example/.Main") == "am start --display 0 -n com.example/.Main")
        check("cmd: launch w/ extra args", DisplayOps.launchCommand(0, null, "--user 3 -f") == "am start --display 0 --user 3 -f")
        check("cmd: launch bare", DisplayOps.launchCommand(0) == "am start --display 0")
        check("cmd: launch blank component -> bare", DisplayOps.launchCommand(0, "  ") == "am start --display 0")
        check("cmd: stop", DisplayOps.stopCommand("com.example") == "am force-stop com.example")
        check("cmd: mute", DisplayOps.muteCommand("com.example") == "appops set --user 0 com.example PLAY_AUDIO ignore")
        check("cmd: mute user 10", DisplayOps.muteCommand("com.example", 10) == "appops set --user 10 com.example PLAY_AUDIO ignore")
        check("cmd: unmute allow", DisplayOps.unmuteCommand("com.example", 0, "allow") == "appops set --user 0 com.example PLAY_AUDIO allow")
        check("cmd: dumpsys", DisplayOps.displayDumpCommand() == "dumpsys display")

        // ---- parseDisplayId：dumpsys display mViewports ----
        val sample = "mViewports=[DisplayViewport{type=INTERNAL, valid=true, isActive=true, displayId=0, uniqueId='local:4630946797824131201', physicalPort=129, orientation=0, logicalWidth=1440, logicalHeight=3040}]"
        check("display: first viewport id 0", DisplayOps.parseDisplayId(sample) == 0)
        check("display: uniqueId filter", DisplayOps.parseDisplayId(sample, "4630946797824131201") == 0)
        check("display: uniqueId miss -> null", DisplayOps.parseDisplayId(sample, "no-such-id") == null)
        val external = sample.replace("displayId=0", "displayId=42").replace("local:4630946797824131201", "local:99")
        check("display: second viewport id 42", DisplayOps.parseDisplayId(external) == 42)
        check("display: null input -> null", DisplayOps.parseDisplayId(null) == null)
        check("display: empty input -> null", DisplayOps.parseDisplayId("") == null)
        check("display: no viewport -> null", DisplayOps.parseDisplayId("no viewports here") == null)
        check("display: viewport without displayId -> null", DisplayOps.parseDisplayId("DisplayViewport{type=INTERNAL, uniqueId='local:x'}") == null)

        // ---- MuteLedger：台账读写往返 ----
        val ledger = File(System.getProperty("java.io.tmpdir"), "dsh_display_check_ledger")
        ledger.delete()
        MuteLedger(ledger).apply {
            put("com.a", "default", 0)
            put("com.b", "allow", 0)
        }
        val reloaded = MuteLedger(ledger)
        check("ledger: size 2 after reload", reloaded.size() == 2)
        check("ledger: get com.a", reloaded.get("com.a") == "default" to 0)
        check("ledger: contains", reloaded.contains("com.b") && !reloaded.contains("com.c"))
        reloaded.remove("com.a")
        check("ledger: after remove", !reloaded.contains("com.a") && reloaded.size() == 1)
        check("ledger: packages", reloaded.packages() == listOf("com.b"))
        val restored = MuteLedger(File(System.getProperty("java.io.tmpdir"), "dsh_display_check_ledger2"))
        restored.put("com.c", "ignore", 0)
        check("ledger: restoreAll count 1", restored.restoreAll { _, _, _ -> true } == 1)
        check("ledger: restoreAll clears", restored.size() == 0)

        // ---- parseMode / restoreMode ----
        check("mode: parse ignore", MuteLedger.parseMode("  PLAY_AUDIO: ignore; time=123") == "ignore")
        check("mode: parse default", MuteLedger.parseMode("no ops here") == "default")
        check("mode: restore default -> allow", MuteLedger.restoreMode("default") == "allow")
        check("mode: restore ignore -> ignore", MuteLedger.restoreMode("ignore") == "ignore")

        if (failures > 0) {
            println("FR-CAP-4 display check: $failures FAILURE(S)")
            System.exit(1)
        }
        println("FR-CAP-4 display check: ALL PASS")
    }
}