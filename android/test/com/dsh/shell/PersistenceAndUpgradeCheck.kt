package com.dsh.shell

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * BUG-PERSIST-1 / BUG-PERSIST-2 / BUG-UPGRADE-1 / D-QA-17 主机侧 JVM 回归自检：
 *  1) ProfilePatchMerge：DSH 0.4 cordis.patch.yml 无损合并边界用例（首装/保留用户主题与模型/
 *     升级仅补缺项/用户主动删条目不回灌/旧 [] 升级/非数组结构原样保留）；
 *  2) EngineInstaller.decideEnsure：APK 覆盖升级替换旧出厂基线，同时绝不降级 OTA 引擎；
 *  3) LoopbackPort：单机固定端口落盘复用、忙时重试与回退 0、孤儿 origin 识别；
 *  4) LanLoopbackRelay：listenPort != targetPort 解耦转发实测（切 LAN 不改 WebView origin）；
 *  5) DeepLink：D-QA-17 新增原生 host 枚举（PERMISSIONS/ENGINE/DIAGNOSTICS/AUTOMATION）。
 */
object PersistenceAndUpgradeCheck {
    private var passed = 0
    private var failed = 0

    private fun check(name: String, cond: Boolean, detail: String = "") {
        if (cond) {
            passed++
            println("PASS $name")
        } else {
            failed++
            println("FAIL $name $detail")
        }
    }

    @JvmStatic
    fun main(args: Array<String>) {
        checkProfilePatchMerge()
        checkDecideEnsureUpgrade()
        checkLoopbackPort()
        checkLanLoopbackRelayDecoupledPort()
        checkDeepLinkTargets()
        println("PersistenceAndUpgradeCheck: $passed/${passed + failed} passed, failed=$failed")
        if (failed > 0) System.exit(1)
    }

    private fun checkProfilePatchMerge() {
        val tplV1 = """
            # template header
            - insert:
              - id: android-device
                name: '@dsh-android/plugin-device'
            - insert:
              - id: android-settings
                name: '@dsh-android/plugin-android-settings'
            - id: agent-default-model
              name: '@deepseek-ai/dsh-agent-default-model'
              config:
                provider: deepseek-official
                model: deepseek-flash
        """.trimIndent() + "\n"

        // 1) 首装（用户文件不存在）
        val rFresh = ProfilePatchMerge.merge(null, tplV1, emptySet())
        check("patch fresh: ok & verbatim", rFresh.ok && rFresh.text == tplV1)
        check("patch fresh: keys extracted",
            rFresh.templateKeys == listOf("insert:android-device", "insert:android-settings", "id:agent-default-model"),
            rFresh.templateKeys.toString())

        // 2) 用户改了深色模式 + deepseek 主题 + 切默认模型后，同版本重启零改写
        val userEdited = """
            # template header
            - insert:
              - id: android-device
                name: '@dsh-android/plugin-device'
            - insert:
              - id: android-settings
                name: '@dsh-android/plugin-android-settings'
            - id: agent-default-model
              name: '@deepseek-ai/dsh-agent-default-model'
              config:
                provider: custom-teleai
                model: xing4.1-preview
            - id: ui-theme
              name: '@deepseek-ai/dsh-client-ui-theme'
              config:
                mode: dark
            - id: ui-skin-claude-style
              name: dsh-claude-style
              config:
                brand: deepseek
                sodium: on
        """.trimIndent() + "\n"
        val rKeep = ProfilePatchMerge.merge(userEdited, tplV1, rFresh.templateKeys.toSet())
        check("patch keep: no rewrite needed", rKeep.ok && rKeep.text == null && rKeep.appended.isEmpty())

        // 3) 新版 APK 模板新增 exec-host 壳层条目：只追加缺失项，用户深色/deepseek/模型一字不改
        val tplV2 = tplV1 + """
            - insert:
              - id: exec-host
                name: '@deepseek-ai/dsh-exec-host'
        """.trimIndent() + "\n"
        val rUpgrade = ProfilePatchMerge.merge(userEdited, tplV2, rFresh.templateKeys.toSet())
        val merged = rUpgrade.text ?: ""
        check("patch upgrade: only exec-host appended",
            rUpgrade.ok && rUpgrade.appended == listOf("insert:exec-host"), rUpgrade.appended.toString())
        check("patch upgrade: dark mode preserved", merged.contains("mode: dark"))
        check("patch upgrade: deepseek brand preserved", merged.contains("brand: deepseek"))
        check("patch upgrade: custom model preserved", merged.contains("xing4.1-preview") && !merged.contains("deepseek-flash"))
        check("patch upgrade: new exec-host added", merged.contains("@deepseek-ai/dsh-exec-host"))

        // 4) 用户主动删除已补过的可选条目 android-settings，下次启动不回灌
        val userRemovedOptional = """
            - insert:
              - id: android-device
                name: '@dsh-android/plugin-device'
            - id: agent-default-model
              name: '@deepseek-ai/dsh-agent-default-model'
              config:
                provider: custom-teleai
                model: xing4.1-preview
        """.trimIndent() + "\n"
        val rNoResurrect = ProfilePatchMerge.merge(userRemovedOptional, tplV1, rFresh.templateKeys.toSet())
        check("patch deleted optional: not resurrected",
            rNoResurrect.ok && rNoResurrect.text == null && rNoResurrect.appended.isEmpty())

        // 5) 旧设备空流式数组 `[]` 升级：去掉 `[]` 并补齐模板条目
        val rEmptyFlow = ProfilePatchMerge.merge("# legacy empty\n[]\n", tplV1, emptySet())
        val flowText = rEmptyFlow.text ?: ""
        check("patch flow []: upgraded cleanly",
            rEmptyFlow.ok && !flowText.contains("\n[]") && flowText.contains("@dsh-android/plugin-device"))

        // 6) 无法识别的非数组结构：绝不改写，保护用户文件
        val rBad = ProfilePatchMerge.merge("not_a_list: true\nfoo: bar\n", tplV1, emptySet())
        check("patch unparseable: untouched (ok=false, text=null)", !rBad.ok && rBad.text == null)
    }

    private fun checkDecideEnsureUpgrade() {
        // 4-arg 兼容签名（EngineRealPackageE2E 契约）：有效 current 保守保留
        check("decideEnsure 4-arg keeps valid OTA current",
            EngineInstaller.decideEnsure("ota6000000000000", "ffffffffffffffff", true, false) ==
                EngineInstaller.EnsureDecision.KEEP_CURRENT)

        // 5-arg OTA 用户：current != recordedBaseline，APK 升级绝不降级 OTA 引擎
        check("decideEnsure 5-arg preserves OTA engine on APK upgrade",
            EngineInstaller.decideEnsure(
                current = "ota9999999999999",
                assetSha16 = "newapk2222222222",
                currentDirOk = true,
                baselineDirOk = false,
                recordedBaselineSha16 = "oldapk1111111111",
            ) == EngineInstaller.EnsureDecision.KEEP_CURRENT)

        // 5-arg 覆盖安装（BUG-UPGRADE-1 根治）：current == oldBaseline 且新 APK 载荷变了 → 重装新基线
        check("decideEnsure 5-arg upgrades factory baseline on in-place APK update (reinstall)",
            EngineInstaller.decideEnsure(
                current = "oldapk1111111111",
                assetSha16 = "newapk2222222222",
                currentDirOk = true,
                baselineDirOk = false,
                recordedBaselineSha16 = "oldapk1111111111",
            ) == EngineInstaller.EnsureDecision.REINSTALL_FROM_ASSETS)

        // 5-arg 覆盖安装且新基线目录已在盘（例如回滚过）→ FALLBACK_BASELINE 直接切过去
        check("decideEnsure 5-arg switches to existing new baseline dir",
            EngineInstaller.decideEnsure(
                current = "oldapk1111111111",
                assetSha16 = "newapk2222222222",
                currentDirOk = true,
                baselineDirOk = true,
                recordedBaselineSha16 = "oldapk1111111111",
            ) == EngineInstaller.EnsureDecision.FALLBACK_BASELINE)

        // 历史旧版覆盖安装（无 engine-baseline-sha16 且非 OTA）→ 必须升级到新 APK 载荷
        check("decideEnsure legacy pre-baseline install upgrades on APK update",
            EngineInstaller.decideEnsure(
                current = "legacy1111111111",
                assetSha16 = "newapk2222222222",
                currentDirOk = true,
                baselineDirOk = false,
                recordedBaselineSha16 = null,
                currentIsOta = false,
            ) == EngineInstaller.EnsureDecision.REINSTALL_FROM_ASSETS)

        // 历史旧版无 baseline 文件但已标记为 OTA → 绝不降级
        check("decideEnsure legacy OTA engine preserved even without baseline file",
            EngineInstaller.decideEnsure(
                current = "ota8888888888888",
                assetSha16 = "newapk2222222222",
                currentDirOk = true,
                baselineDirOk = false,
                recordedBaselineSha16 = null,
                currentIsOta = true,
            ) == EngineInstaller.EnsureDecision.KEEP_CURRENT)

        // markOtaEngine / isOtaEngine + journal 判定 + ProotRuntime.needsBinaryUpdate 实测
        val otaTmp = File(System.getProperty("java.io.tmpdir"), "dsh-ota-check-${System.nanoTime()}").apply { mkdirs() }
        try {
            val legacySha = "af1b80505b7b463a"
            File(otaTmp, "engine-$legacySha").mkdirs()
            check("isOtaEngine false for legacy factory tree (no baseline, no marker, no journal)",
                !EngineInstaller.isOtaEngine(otaTmp, legacySha))
            EngineInstaller.markOtaEngine(otaTmp, legacySha)
            check("isOtaEngine true after markOtaEngine",
                EngineInstaller.isOtaEngine(otaTmp, legacySha))

            val journalDir = File(otaTmp, "journal-case").apply { mkdirs() }
            val jSha = "1234567890abcdef"
            File(journalDir, "engine-$jSha").mkdirs()
            File(journalDir, "engine-update-journal.jsonl").writeText(
                """{"seq":1,"stage":"install","op":"commit","targetVersion":"0.4.1"}""" + "\n",
            )
            check("isOtaEngine true when legacy OTA commit journal exists",
                EngineInstaller.isOtaEngine(journalDir, jSha))

            val prootFile = File(otaTmp, "proot_dynamic")
            val goodBytes = byteArrayOf(1, 2, 3, 4, 5)
            check("ProotRuntime needs update when missing", ProotRuntime.needsBinaryUpdate(prootFile, goodBytes))
            prootFile.writeBytes(byteArrayOf(1, 2, 3))
            check("ProotRuntime needs update on stale bad binary", ProotRuntime.needsBinaryUpdate(prootFile, goodBytes))
            prootFile.writeBytes(goodBytes)
            check("ProotRuntime no-op when binary matches", !ProotRuntime.needsBinaryUpdate(prootFile, goodBytes))
        } finally {
            otaTmp.deleteRecursively()
        }

        // 5-arg 同 APK 普通重启：保留
        check("decideEnsure 5-arg same APK reboot keeps current",
            EngineInstaller.decideEnsure(
                current = "oldapk1111111111",
                assetSha16 = "oldapk1111111111",
                currentDirOk = true,
                baselineDirOk = true,
                recordedBaselineSha16 = "oldapk1111111111",
            ) == EngineInstaller.EnsureDecision.KEEP_CURRENT)

        // current 损坏 → 有基线回落基线，无基线重装
        check("decideEnsure corrupt current falls back to baseline",
            EngineInstaller.decideEnsure("bad0000000000000", "newapk2222222222", false, true, "oldapk1111111111") ==
                EngineInstaller.EnsureDecision.FALLBACK_BASELINE)
        check("decideEnsure corrupt current reinstalls when no baseline",
            EngineInstaller.decideEnsure("bad0000000000000", "newapk2222222222", false, false, "oldapk1111111111") ==
                EngineInstaller.EnsureDecision.REINSTALL_FROM_ASSETS)
    }

    private fun checkLoopbackPort() {
        val (p1, fresh1) = LoopbackPort.choose(null) { 24567 }
        check("port choose fresh assigns valid", p1 == 24567 && fresh1)
        val (p2, fresh2) = LoopbackPort.choose("24567\n") { 29999 }
        check("port choose reuses stored", p2 == 24567 && !fresh2)
        val (p3, fresh3) = LoopbackPort.choose("8787") { 25123 }
        check("port choose rejects LAN port 8787", p3 == 25123 && fresh3)
        val (p4, fresh4) = LoopbackPort.choose("corrupt") { 26789 }
        check("port choose recovers from corrupt file", p4 == 26789 && fresh4)

        val dir = File(System.getProperty("java.io.tmpdir"), "dsh-port-test-${System.nanoTime()}").apply { mkdirs() }
        try {
            val assigned = LoopbackPort.stablePort(dir)
            check("stablePort in valid range", LoopbackPort.isValid(assigned), "port=$assigned")
            check("stablePort persisted across restarts", LoopbackPort.stablePort(dir) == assigned)
            val forEngFree = LoopbackPort.forEngine(dir, isFree = { true }, retries = 1, sleepMs = 0)
            check("forEngine returns stablePort when free", forEngFree == assigned)
            val forEngBusy = LoopbackPort.forEngine(dir, isFree = { false }, retries = 2, sleepMs = 0)
            check("forEngine falls back to 0 when busy", forEngBusy == 0)
            check("forEngine busy fallback does NOT clobber persisted port", LoopbackPort.stablePort(dir) == assigned)
        } finally {
            dir.deleteRecursively()
        }

        val orphans = LoopbackPort.orphanOrigins(
            listOf(
                "http://127.0.0.1:24567/",
                "http://127.0.0.1:38807/",
                "http://127.0.0.1:41195",
                "http://127.0.0.1:8787/",
                "https://platform.deepseek.com/",
            ),
            currentPort = 24567,
        )
        check("orphanOrigins removes stale loopback ports only",
            orphans == listOf("http://127.0.0.1:38807/", "http://127.0.0.1:41195"),
            orphans.toString())
    }

    private fun checkLanLoopbackRelayDecoupledPort() {
        val upstream = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val probe = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val listenPort = probe.localPort
        probe.close()
        val upstreamPort = upstream.localPort
        val echoThread = Thread {
            runCatching {
                upstream.accept().use { s ->
                    val line = s.getInputStream().bufferedReader().readLine()
                    s.getOutputStream().write(("echo:$line\n").toByteArray())
                    s.getOutputStream().flush()
                }
            }
        }.apply { isDaemon = true; start() }
        try {
            val started = LanLoopbackRelay.start("127.0.0.1", upstreamPort, listenPort)
            check("relay decoupled start", started && listenPort != upstreamPort)
            val reply = Socket("127.0.0.1", listenPort).use { c ->
                c.soTimeout = 3000
                c.getOutputStream().write("dsha-ok\n".toByteArray())
                c.getOutputStream().flush()
                c.getInputStream().bufferedReader().readLine()
            }
            check("relay decoupled forwards traffic", reply == "echo:dsha-ok", "got=$reply")
            val rewritten = LanLoopbackRelay.loopbackEntryUrl("http://192.168.1.9:8787/?token=abc", listenPort)
            check("relay loopbackEntryUrl rewrites host+port keeping token",
                rewritten == "http://127.0.0.1:$listenPort/?token=abc", rewritten)
        } finally {
            LanLoopbackRelay.stop()
            runCatching { upstream.close() }
            echoThread.join(1000)
        }
    }

    private fun checkDeepLinkTargets() {
        val perm = DeepLink.Target(DeepLink.Page.PERMISSIONS)
        val eng = DeepLink.Target(DeepLink.Page.ENGINE)
        val diag = DeepLink.Target(DeepLink.Page.DIAGNOSTICS)
        val auto = DeepLink.Target(DeepLink.Page.AUTOMATION)
        check("deeplink PERMISSIONS label/webQuery", perm.label == "permissions" && perm.webQuery == "permissions")
        check("deeplink ENGINE label/webQuery", eng.label == "engine" && eng.webQuery == "engine")
        check("deeplink DIAGNOSTICS label/webQuery", diag.label == "diagnostics" && diag.webQuery == "diagnostics")
        check("deeplink AUTOMATION label/webQuery", auto.label == "automation" && auto.webQuery == "automation")
    }
}
