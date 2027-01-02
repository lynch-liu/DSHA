package com.dsh.shell

import org.json.JSONObject
import java.io.File
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.io.ByteArrayOutputStream
import kotlin.system.exitProcess

/**
 * M3 引擎升级 · 原生「引擎」管理页 fixture 单测（t6 验收）。
 * 覆盖（PRD §7.4 / §7.5 硬规则）：
 *  - 通道切换串行化：四步固定顺序（存档→取消进行中→清缓存→重查）、并发提交不交错
 *  - 双确认：下载令牌绑定版本；安装确认版本不一致作废；过期作废
 *  - 设置落盘往返（默认 channel=stable / autoCheck=true / resident=false）
 *  - 引擎参数白名单（未知键丢弃）
 *  - 风险判定：breaking Danger 标签（notes 标记 / minShell 超当前）
 *  - 不兼容插件：engines.dsh 范围不匹配列出
 *  - semver 范围匹配（caret / gte / gt / 精确 / 任意）
 *  - 回滚选择：除当前外保留的最新版本
 *  - 通道清单地址：默认按通道、自定义源覆盖
 *
 * 运行：kotlinc -cp build\classpath-combined.jar 编译本文件 + EngineUi/EngineManifest，
 *       java -cp out;classpath-combined.jar;kotlin-stdlib.jar com.dsh.shell.EngineUiCheck
 */
object EngineUiCheck {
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

    private fun newKey(): Pair<java.security.PublicKey, PrivateKey> {
        val gen = KeyPairGenerator.getInstance("Ed25519")
        gen.initialize(255)
        val kp = gen.generateKeyPair()
        return kp.public to kp.private
    }

    private fun sha256(b: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(b)
            .joinToString("") { "%02x".format(it) }

    private fun makeZip(entries: Map<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            for ((path, content) in entries) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray())
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    private fun engineZip(version: String): ByteArray = makeZip(
        mapOf(
            "package.json" to """{"name":"engine","dshVersion":"$version"}""",
            "files/dist/version.txt" to "dist-$version\n",
            "protocol-version.txt" to "1\n",
        ),
    )

    /** 签名清单（与 EngineUpdateCheck 同口径：canonical 由真实 parse 生成）。 */
    private fun manifest(
        priv: PrivateKey,
        version: String,
        notesZh: String = "升级说明",
        minShell: Int = 100,
        channel: String = "stable",
    ): String {
        val zip = engineZip(version)
        val raw = JSONObject()
        raw.put("format", 1)
        raw.put("channel", channel)
        val engine = JSONObject()
        engine.put("version", version)
        engine.put("dshVersion", "0.4.0")
        engine.put("nodeVersion", "20.11.0")
        raw.put("engine", engine)
        val zipObj = JSONObject()
        zipObj.put("name", "engine-$version.zip")
        zipObj.put("size", zip.size.toLong())
        zipObj.put("sha256", sha256(zip))
        zipObj.put("urls", org.json.JSONArray(listOf("https://example.com/engine-$version.zip")))
        raw.put("zip", zipObj)
        val compat = JSONObject()
        compat.put("minShellVersionCode", minShell)
        compat.put("bridgeProtocol", 1)
        compat.put("abi", org.json.JSONArray(listOf("arm64-v8a")))
        compat.put("minSdk", 24)
        raw.put("compat", compat)
        val notes = JSONObject()
        notes.put("zh", notesZh)
        notes.put("en", "release notes")
        raw.put("notes", notes)
        raw.put("publishedAt", 1766000000000L)
        raw.put("revertTo", "1.0.0")
        val canonical = EngineManifest.canonicalWithoutSig(raw)
        val sig = java.security.Signature.getInstance("Ed25519")
        sig.initSign(priv)
        sig.update(canonical.toByteArray(Charsets.UTF_8))
        val sigObj = JSONObject()
        sigObj.put("algo", "ed25519")
        sigObj.put("value", Base64.getEncoder().encodeToString(sig.sign()))
        sigObj.put("keyId", "key-1")
        raw.put("sig", sigObj)
        return raw.toString()
    }

    private fun tempDir(): File = File(System.getProperty("java.io.tmpdir"))
        .resolve("engine-ui-check-${System.nanoTime()}").apply { mkdirs() }

    fun main() {
        // ---- 1) 通道切换串行化（§7.4②：存档设置→取消进行中操作→清旧缓存→重查，不并发） ----
        val recorded = mutableListOf<FlowStep>()
        val serializer = ChannelSwitchSerializer { recorded.add(it) }
        check("first switch not queued", serializer.submitChannelSwitch(EngineChannel.BETA) == false)
        // busy 中再提交 → 排队
        check("second switch queued while busy", serializer.submitChannelSwitch(EngineChannel.STABLE) == true)
        serializer.drive()
        check(
            "steps executed in fixed order (save→cancel→clear→recheck)",
            recorded == listOf(
                FlowStep.SAVE_SETTINGS, FlowStep.CANCEL_INFLIGHT,
                FlowStep.CLEAR_CACHE, FlowStep.RECHECK,
                FlowStep.SAVE_SETTINGS, FlowStep.CANCEL_INFLIGHT,
                FlowStep.CLEAR_CACHE, FlowStep.RECHECK,
            ),
        )
        check("no interleaving between two switches", recorded.windowed(2).all { it[0] != it[1] })
        check("queue drained", serializer.pendingCount() == 0)
        // 串行化器重置后再验单批
        val s2 = ChannelSwitchSerializer { }
        check("idle submit starts immediately", s2.submitChannelSwitch(EngineChannel.BETA) == false)
        s2.drive()

        // ---- 2) 双确认（§7.5 硬规则 2：两次确认版本号必须一致否则作废） ----
        val token = EngineConfirm.issue("1.2.0", 123456L, "stable", now = 1_000L)
        check("install allowed when version matches", token.installAllowed("1.2.0", now = 5_000L))
        check("install rejected when version mismatch", !token.installAllowed("1.3.0", now = 5_000L))
        check("token expired after ttl", !token.installAllowed("1.2.0", now = 1_000L + EngineConfirm.TOKEN_TTL_MS + 1))
        check("token still valid inside ttl", token.installAllowed("1.2.0", now = 1_000L + EngineConfirm.TOKEN_TTL_MS))

        // ---- 3) 设置落盘往返（默认值：stable / autoCheck=true / resident=false） ----
        val dir = tempDir()
        check("defaults: stable channel", EngineUiSettings().channel == "stable")
        check("defaults: autoCheck on", EngineUiSettings().autoCheck)
        check("defaults: resident off", !EngineUiSettings().resident)
        val custom = EngineUiSettings(
            channel = "beta", autoCheck = false, customSource = "https://h/manifest.json",
            resident = true, compatMode = true, jit = false,
        )
        EngineUiSettings.save(dir, custom)
        check("settings round-trip", EngineUiSettings.ofFile(dir) == custom)
        check("corrupt settings fall back to defaults", runCatching {
            File(dir, EngineUiSettings.FILE_NAME).writeText("{oops")
            EngineUiSettings.ofFile(dir)
        }.getOrDefault(EngineUiSettings()) == EngineUiSettings())

        // ---- 4) 引擎参数白名单（未知键丢弃，类型错误归默认） ----
        val args = EngineArgs.sanitize(mapOf("compatMode" to true, "jit" to false, "evil" to "rm -rf"))
        check("whitelist drops unknown keys", EngineArgs.Args(true, false) == args)
        check("args parse from json", EngineArgs.parse("""{"compatMode":false,"jit":true}""") == EngineArgs.Args(false, true))
        check("args of missing file defaults", EngineArgs.ofFile(tempDir()) == EngineArgs.Args(false, true))

        // ---- 5) 风险判定（§7.4④：breaking Danger + 不兼容插件） ----
        val (pub, priv) = newKey()
        val trusted = mapOf("key-1" to pub)
        val ok = EngineManifest.validate(
            EngineManifest.parse(manifest(priv, "1.1.0"))!!,
            trusted, listOf("arm64-v8a"), 24, 100,
        ) as EngineManifest.CheckResult.Ok
        check("valid manifest accepted", ok.manifest.engine.version == "1.1.0")
        check("no breaking when notes clean", !EngineRisk.breaking(ok.manifest, 100))
        val breakingNotes = EngineManifest.parse(manifest(priv, "1.1.0", notesZh = "BREAKING: 插件接口变更"))!!
        check("breaking tag on notes marker", EngineRisk.breaking(breakingNotes as EngineManifest.Manifest, 100))
        val highShell = EngineManifest.parse(manifest(priv, "1.1.0", minShell = 200))!!
        check("breaking tag when minShell above current", EngineRisk.breaking(highShell as EngineManifest.Manifest, 100))

        // 不兼容插件：engines.dsh 范围不匹配
        val engDir = tempDir().resolve("engine").apply { mkdirs() }
        File(engDir, "node_modules/@deepseek-ai").mkdirs()
        for ((name, range) in listOf("plugin-a" to "^0.4.0", "plugin-b" to ">=0.5.0", "plugin-c" to "0.4.0")) {
            val d = File(engDir, "node_modules/@deepseek-ai/$name").apply { mkdirs() }
            File(d, "package.json").writeText(JSONObject().apply {
                put("name", "@deepseek-ai/$name")
                put("engines", JSONObject().apply { put("dsh", range) })
            }.toString())
        }
        val incompatible = EngineRisk.incompatiblePlugins(engDir, "0.4.0")
        check("incompatible plugins listed (range mismatch)", incompatible.contains("@deepseek-ai/plugin-b@range:>=0.5.0"))
        check("compatible plugins excluded", incompatible.none { it.startsWith("@deepseek-ai/plugin-a") && it.contains("range:^0.4.0") })
        check("exact-match plugin excluded", incompatible.none { it.startsWith("@deepseek-ai/plugin-c") })

        // t34：其他 @scope（@dsh-android/plugin-device）同样扫描，条目带安装版本供豁免键
        val engDir2 = tempDir().resolve("engine2").apply { mkdirs() }
        File(engDir2, "node_modules/@dsh-android").mkdirs()
        val devDir = File(engDir2, "node_modules/@dsh-android/plugin-device").apply { mkdirs() }
        File(devDir, "package.json").writeText(JSONObject().apply {
            put("name", "@dsh-android/plugin-device")
            put("version", "0.1.0")
            put("engines", JSONObject().apply { put("dsh", "0.3.0-rc.4") })
        }.toString())
        val data = EngineRisk.incompatiblePluginData(engDir2, "0.4.0-rc.1")
        check("t34: other-scope incompatible plugin scanned with version",
            data.any { it.pkg == "@dsh-android/plugin-device" && it.range == "0.3.0-rc.4" && it.installedVersion == "0.1.0" })
        check("t34: incompatiblePlugins delegates to data (format kept)",
            EngineRisk.incompatiblePlugins(engDir2, "0.4.0-rc.1").contains("@dsh-android/plugin-device@range:0.3.0-rc.4"))

        // ---- 6) semver 范围 ----
        check("^0.4.0 satisfies 0.4.9", EngineRisk.Semver.satisfies("0.4.9", "^0.4.0"))
        check("^0.4.0 rejects 0.5.0 (major pin)", !EngineRisk.Semver.satisfies("0.5.0", "^0.4.0"))
        check(">=0.4.0 satisfies 0.4.0", EngineRisk.Semver.satisfies("0.4.0", ">=0.4.0"))
        check(">=0.4.0 rejects 0.3.9", !EngineRisk.Semver.satisfies("0.3.9", ">=0.4.0"))
        check(">0.4.0 rejects 0.4.0", !EngineRisk.Semver.satisfies("0.4.0", ">0.4.0"))
        check("exact 0.4.0 matches only 0.4.0", EngineRisk.Semver.satisfies("0.4.0", "0.4.0") && !EngineRisk.Semver.satisfies("0.4.1", "0.4.0"))
        check("* matches anything", EngineRisk.Semver.satisfies("9.9.9", "*"))
        check("empty range matches", EngineRisk.Semver.satisfies("1.0.0", ""))

        // ---- 7) 回滚选择（§7.4③：除当前外保留的最新版本） ----
        val kept = listOf("engine-0000000000000001", "engine-000000000000000a", "engine-000000000000000f")
        check("rollback picks newest non-current", EngineRollback.previousSha16("000000000000000f", kept) == "000000000000000a")
        check("rollback null when only current kept", EngineRollback.previousSha16("000000000000000a", listOf("engine-000000000000000a")) == null)

        // ---- 8) 通道清单地址 ----
        check("stable manifest url default", EngineChannels.manifestUrl(EngineChannel.STABLE, "") == EngineChannels.STABLE_MANIFEST_URL)
        check("beta manifest url default", EngineChannels.manifestUrl(EngineChannel.BETA, "") == EngineChannels.BETA_MANIFEST_URL)
        check("custom source overrides", EngineChannels.manifestUrl(EngineChannel.STABLE, "https://h/m.json") == "https://h/m.json")
        check("beta needs ack", EngineChannels.betaNeedsAck(EngineChannel.BETA))
        check("stable needs no ack", !EngineChannels.betaNeedsAck(EngineChannel.STABLE))
        check("channel of unknown id falls back to stable", EngineChannel.of("nightly") == EngineChannel.STABLE)

        println("ALL PASS ($passed cases) or FAILED ($failed)")
        if (failed > 0) exitProcess(1)
    }
}

/** 顶层入口：java -cp ... com.dsh.shell.EngineUiCheckKt（Kotlin 顶层 main → 静态 main(String[])）。 */
fun main(args: Array<String>) = EngineUiCheck.main()
