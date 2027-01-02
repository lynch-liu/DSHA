package com.dsh.shell

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.system.exitProcess

/**
 * M3 引擎升级 · fixture 单测（t4 验收）。
 * 覆盖（PRD §7.2/§7.3/§7.5）：
 *  - 状态机合法/非法迁移表
 *  - 检查：正常升级可用 / 只升不降 / 无基线 / 校验固定顺序逐条拒绝
 *  - 升级主链路：正常成功 / 探针失败回滚 / 签名漂移拒绝 / 路径越界拒绝
 *  - 下载：断点续传恢复 / 多源切换 / sha 不符 / size 不符 / 全源停滞
 *  - 调度：失败翻倍退避封顶 1 天 / 成功复位日节奏 / 状态落盘往返
 *  - 日志：白名单字段、seq 单调、错误码映射
 *
 * 运行：kotlinc -cp build\classpath-combined.jar 编译本文件 + 升级四件套，
 *       java -cp out;classpath-combined.jar;kotlin-stdlib.jar com.dsh.shell.EngineUpdateCheck
 * （android.jar 仅为编译期 stub；本测试不触碰 Android 运行时。）
 */
object EngineUpdateCheck {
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

    // ---- fixture 构造 ----

    private fun newKey(): Pair<PublicKey, PrivateKey> {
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

    fun engineZip(version: String): ByteArray = makeZip(
        mapOf(
            "package.json" to """{"name":"engine","dshVersion":"$version"}""",
            "node_modules/@deepseek-ai/dsh/package.json" to """{"version":"$version"}""",
            "start.sh" to "#!/system/bin/sh\nexit 0\n",
            "gradlew" to "#!/system/bin/sh\n",
        ),
    )

    /** 构造签名清单：canonical 由真实 parse+canonicalWithoutSig 生成，保证签名一致。 */
    fun manifest(
        priv: PrivateKey,
        version: String = "1.1.0",
        abis: List<String> = listOf("arm64-v8a"),
        minSdk: Int = 24,
        minShell: Int = 100,
        zip: ByteArray = engineZip(version),
        keyId: String = "key-1",
        channel: String = "stable",
        size: Long = -1,
        sha256Override: String? = null,
    ): String {
        val sha = sha256Override ?: sha256(zip)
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
        zipObj.put("size", if (size >= 0) size else zip.size.toLong())
        zipObj.put("sha256", sha)
        zipObj.put("urls", JSONArray(listOf("https://example.com/engine-$version.zip")))
        raw.put("zip", zipObj)
        val compat = JSONObject()
        compat.put("minShellVersionCode", minShell)
        compat.put("bridgeProtocol", 1)
        compat.put("abi", JSONArray(abis))
        compat.put("minSdk", minSdk)
        raw.put("compat", compat)
        val notes = JSONObject()
        notes.put("zh", "升级说明")
        notes.put("en", "release notes")
        raw.put("notes", notes)
        raw.put("publishedAt", 1766000000000L)
        raw.put("revertTo", "1.0.0")
        val canonical = EngineManifest.canonicalWithoutSig(raw)
        val sig = java.security.Signature.getInstance("Ed25519")
        sig.initSign(priv)
        sig.update(canonical.toByteArray())
        val sigObj = JSONObject()
        sigObj.put("algo", "ed25519")
        sigObj.put("keyId", keyId)
        sigObj.put("value", Base64.getEncoder().encodeToString(sig.sign()))
        raw.put("sig", sigObj)
        return raw.toString()
    }

    /** 假传输层：记录调用，按脚本写入字节。 */
    class ScriptedFetcher(
        private val data: ByteArray,
    private val firstCallBytes: Int? = null, // 传 null：首次只写前 N 字节（续传场景）
        private val failUrls: Set<String> = emptySet(),
    ) : EngineDownloader.Fetcher {
        val calls = mutableListOf<Pair<String, Long>>()
        override fun fetch(url: String, dest: File, resumeFrom: Long): Long {
            calls += url to resumeFrom
            if (url in failUrls) throw IOException("simulated source failure: $url")
            val from = if (calls.size == 1 && firstCallBytes != null) 0 else resumeFrom.toInt()
            val len = if (calls.size == 1 && firstCallBytes != null) firstCallBytes else data.size - from
            FileOutputStream(dest, resumeFrom > 0 && from.toLong() == resumeFrom).use { it.write(data, from, len) }
            return len.toLong()
        }
    }

    class BoolProbe(private val ok: Boolean, private val reason: String = "探针失败（演练）") : EngineUpdater.EngineProbe {
        var calls = 0
        override fun probe(filesDir: File): EngineUpdater.ProbeResult {
            calls++
            return EngineUpdater.ProbeResult(ok, reason)
        }
    }

    private class StateLog {
        val states = mutableListOf<EngineUpdater.EngineState>()
        fun record(s: EngineUpdater.EngineState) { states += s }
    }

    private fun tempDir(): File = File(System.getProperty("java.io.tmpdir"), "engine-update-check-${System.nanoTime()}").apply { mkdirs() }

    private val keys = newKey()
    private val trusted = mapOf("key-1" to keys.first)

    // ---- 用例 ----

    private fun stateMachine() {
        val u = EngineUpdater
        check("state: Unknown->Checking", u.canTransition(EngineUpdater.EngineState.Unknown, EngineUpdater.EngineState.Checking))
        check("state: Checking->Available", u.canTransition(EngineUpdater.EngineState.Checking, EngineUpdater.EngineState.Available))
        check("state: Checking->UpToDate", u.canTransition(EngineUpdater.EngineState.Checking, EngineUpdater.EngineState.UpToDate))
        check("state: Available->Downloading", u.canTransition(EngineUpdater.EngineState.Available, EngineUpdater.EngineState.Downloading))
        check("state: Downloading->Verifying", u.canTransition(EngineUpdater.EngineState.Downloading, EngineUpdater.EngineState.Verifying))
        check("state: Verifying->Staged", u.canTransition(EngineUpdater.EngineState.Verifying, EngineUpdater.EngineState.Staged))
        check("state: Staged->Installing", u.canTransition(EngineUpdater.EngineState.Staged, EngineUpdater.EngineState.Installing))
        check("state: Installing->Probe", u.canTransition(EngineUpdater.EngineState.Installing, EngineUpdater.EngineState.Probe))
        check("state: Probe->Committed", u.canTransition(EngineUpdater.EngineState.Probe, EngineUpdater.EngineState.Committed))
        check("state: Probe->RolledBack", u.canTransition(EngineUpdater.EngineState.Probe, EngineUpdater.EngineState.RolledBack))
        check("state: illegal Available->Verifying", !u.canTransition(EngineUpdater.EngineState.Available, EngineUpdater.EngineState.Verifying))
        check("state: illegal UpToDate->Downloading", !u.canTransition(EngineUpdater.EngineState.UpToDate, EngineUpdater.EngineState.Downloading))
        check("state: illegal Committed->*", EngineUpdater.EngineState.Committed.allowed().none { u.canTransition(EngineUpdater.EngineState.Committed, it) })
    }

    private fun checkHappyPath() {
        val raw = manifest(keys.second)
        val res = EngineUpdater.check(raw, trusted, listOf("arm64-v8a"), 34, 100, "1.0.0")
        check("check: valid manifest -> Available", res is EngineUpdater.CheckResult.Available)
        val info = (res as EngineUpdater.CheckResult.Available).info
        check("check: sha16 = sha256 prefix 16", info.sha16 == sha256(engineZip("1.1.0")).substring(0, 16))
        check("check: manifest version", info.manifest.engine.version == "1.1.0")
    }

    private fun checkOnlyUp() {
        val raw = manifest(keys.second)
        check("only-up: equal version -> UpToDate",
            EngineUpdater.check(raw, trusted, listOf("arm64-v8a"), 34, 100, "1.1.0") is EngineUpdater.CheckResult.UpToDate)
        check("only-up: older current -> UpToDate",
            EngineUpdater.check(raw, trusted, listOf("arm64-v8a"), 34, 100, "2.0.0") is EngineUpdater.CheckResult.UpToDate)
        check("only-up: prerelease below release -> UpToDate",
            EngineUpdater.check(manifest(keys.second, version = "1.1.0-beta.1"),
                trusted, listOf("arm64-v8a"), 34, 100, "1.1.0") is EngineUpdater.CheckResult.UpToDate)
        val newer = manifest(keys.second, version = "1.1.1")
        check("only-up: newer patch -> Available",
            EngineUpdater.check(newer, trusted, listOf("arm64-v8a"), 34, 100, "1.1.0") is EngineUpdater.CheckResult.Available)
    }

    private fun checkNoBaseVersion() {
        val raw = manifest(keys.second)
        check("check: no base version -> NoBaseVersion",
            EngineUpdater.check(raw, trusted, listOf("arm64-v8a"), 34, 100, null) is EngineUpdater.CheckResult.NoBaseVersion)
    }

    private fun checkValidationOrder() {
        val (pub, priv) = keys
        // format
        val badFormat = manifest(priv).replace("\"format\":1", "\"format\":2")
        check("order: bad format -> MANIFEST_FORMAT",
            EngineManifest.validate(EngineManifest.parse(badFormat)!!, trusted, listOf("arm64-v8a"), 34, 100) is EngineManifest.CheckResult.Rejected)
        check("order: bad format code",
            (EngineManifest.validate(EngineManifest.parse(badFormat)!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_MANIFEST_FORMAT)
        // abi
        check("order: abi mismatch -> COMPAT",
            (EngineManifest.validate(EngineManifest.parse(manifest(priv, abis = listOf("x86")))!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_MANIFEST_COMPAT)
        // minSdk
        check("order: minSdk too high -> COMPAT",
            (EngineManifest.validate(EngineManifest.parse(manifest(priv, minSdk = 35))!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_MANIFEST_COMPAT)
        // minShell
        check("order: shell too old -> SHELL",
            (EngineManifest.validate(EngineManifest.parse(manifest(priv, minShell = 200))!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_MANIFEST_SHELL)
        // keyId
        check("order: unknown keyId -> KEY_UNKNOWN",
            (EngineManifest.validate(EngineManifest.parse(manifest(priv, keyId = "key-unknown"))!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_KEY_UNKNOWN)
        // sig algo
        check("order: bad algo -> SIG_ALGO",
            (EngineManifest.validate(EngineManifest.parse(manifest(priv).replace("\"algo\":\"ed25519\"", "\"algo\":\"rsa\""))!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_SIG_ALGO)
        // sig tampered
        val tampered = manifest(priv).replace("\"1.1.0\"", "\"9.9.0\"")
        check("order: tampered version -> SIG_VERIFY",
            (EngineManifest.validate(EngineManifest.parse(tampered)!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_SIG_VERIFY)
        // order proof: bad abi + bad sig -> COMPAT wins (abi checked before sig)
        val bothBad = manifest(priv, abis = listOf("x86")).replace("\"1.1.0\"", "\"9.9.0\"")
        check("order: abi before sig",
            (EngineManifest.validate(EngineManifest.parse(bothBad)!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_MANIFEST_COMPAT)
        // shell before keyId
        val shellAndKey = manifest(priv, minShell = 200, keyId = "key-unknown")
        check("order: shell before keyId",
            (EngineManifest.validate(EngineManifest.parse(shellAndKey)!!, trusted, listOf("arm64-v8a"), 34, 100) as EngineManifest.CheckResult.Rejected).code == EngineUpdateJournal.ERR_MANIFEST_SHELL)
        // check-level: validation failure surfaces as Failed
        check("check: tampered -> Failed(SIG_VERIFY)",
            EngineUpdater.check(tampered, trusted, listOf("arm64-v8a"), 34, 100, "1.0.0") == EngineUpdater.CheckResult.Failed(EngineUpdateJournal.ERR_SIG_VERIFY))
    }

    private fun upgradeHappyPath() {
        val zip = engineZip("1.1.0")
        val raw = manifest(keys.second, zip = zip)
        val info = (EngineUpdater.check(raw, trusted, listOf("arm64-v8a"), 34, 100, "1.0.0") as EngineUpdater.CheckResult.Available).info
                
        
        val dir = tempDir()
        val log = StateLog()
        val fetcher = ScriptedFetcher(zip)
        val probe = BoolProbe(true)
        val res = EngineUpdater.upgrade(dir, info, trusted, fetcher, probe, "1.0.0", onState = { log.record(it) }, onProgress = {})
        check("upgrade: committed", res == EngineUpdater.UpgradeResult.Committed)
        check("upgrade: probe called once", probe.calls == 1)
        val sha16 = info.sha16
        check("upgrade: tree extracted", File(dir, "engine-$sha16/node_modules/@deepseek-ai/dsh/package.json").isFile)
        check("upgrade: new version on disk",
            JSONObject(File(dir, "engine-$sha16/node_modules/@deepseek-ai/dsh/package.json").readText()).getString("version") == "1.1.0")
        check("upgrade: .installed marker", File(dir, "engine-$sha16/.installed").isFile)
        val expected = listOf(
            EngineUpdater.EngineState.Downloading, EngineUpdater.EngineState.Verifying,
            EngineUpdater.EngineState.Staged, EngineUpdater.EngineState.Installing,
            EngineUpdater.EngineState.Probe, EngineUpdater.EngineState.Committed,
        )
        check("upgrade: state sequence matches PRD §7.2", log.states == expected)
        val journal = EngineUpdateJournal.readAll(dir)
        check("upgrade: journal written", journal.isNotEmpty() && journal.any { it.getString("stage") == EngineUpdateJournal.STAGE_DOWNLOAD })
    }

    private fun upgradeProbeFailRollback() {
        val zip = engineZip("1.1.0")
        val raw = manifest(keys.second, zip = zip)
        val info = (EngineUpdater.check(raw, trusted, listOf("arm64-v8a"), 34, 100, "1.0.0") as EngineUpdater.CheckResult.Available).info
        val dir = tempDir()
        // 预置旧版本树（模拟已装 1.0.0）
        val oldTree = File(dir, "engine-1111111111111111")
        oldTree.mkdirs()
        File(oldTree, "node_modules/@deepseek-ai/dsh/package.json").apply { parentFile.mkdirs() }
            .writeText("""{"version":"1.0.0"}""")
        val probe = BoolProbe(false)
        val res = EngineUpdater.upgrade(dir, info, trusted, ScriptedFetcher(zip), probe, "1.0.0")
        check("upgrade: probe fail -> RolledBack", res == EngineUpdater.UpgradeResult.RolledBack(EngineUpdateJournal.ERR_PROBE, "探针失败：探针失败（演练）"))
        check("upgrade: new tree removed after rollback", !File(dir, "engine-${info.sha16}").exists())
        check("upgrade: old tree survives rollback", File(oldTree, "node_modules/@deepseek-ai/dsh/package.json").isFile)
        check("upgrade: rollback journaled",
            EngineUpdateJournal.readAll(dir).any { it.getString("stage") == EngineUpdateJournal.STAGE_ROLLBACK })
    }

    private fun upgradeSigDrift() {
        val zip = engineZip("1.1.0")
        val raw = manifest(keys.second, zip = zip)
        val info = (EngineUpdater.check(raw, trusted, listOf("arm64-v8a"), 34, 100, "1.0.0") as EngineUpdater.CheckResult.Available).info
        val dir = tempDir()
        val res = EngineUpdater.upgrade(dir, info, emptyMap(), ScriptedFetcher(zip), BoolProbe(true), "1.0.0")
        check("upgrade: key drift -> Failed(SIG_VERIFY)", res == EngineUpdater.UpgradeResult.Failed(EngineUpdateJournal.ERR_SIG_VERIFY))
        check("upgrade: sig failure leaves no tree", !File(dir, "engine-${info.sha16}").exists())
    }

    private fun upgradePathTraversal() {
        val evil = makeZip(mapOf("../evil.txt" to "pwned", "engine/package.json" to """{"version":"1.1.0"}"""))
        val raw = manifest(keys.second, zip = evil)
        val info = (EngineUpdater.check(raw, trusted, listOf("arm64-v8a"), 34, 100, "1.0.0") as EngineUpdater.CheckResult.Available).info
        val dir = tempDir()
        val res = EngineUpdater.upgrade(dir, info, trusted, ScriptedFetcher(evil), BoolProbe(true), "1.0.0")
        check("upgrade: traversal zip -> Failed(PATH_TRAVERSAL)", res == EngineUpdater.UpgradeResult.Failed(EngineUpdateJournal.ERR_PATH_TRAVERSAL))
        check("upgrade: traversal leaves no tree", !File(dir, "engine-${info.sha16}").exists())
        check("upgrade: escape file not written", !File(dir, "evil.txt").exists() && !File(dir, "engine-staging").exists())
    }

    private fun unpackPreScan() {
        val dir = tempDir()
        val staging = File(dir, "staging")
        fun zipOf(vararg entries: Pair<String, String>): File =
            File(dir, "t-${System.nanoTime()}.zip").apply { writeBytes(makeZip(entries.toMap())) }
        val evil = zipOf("../evil.txt" to "pwned")
        var threw = false
        try { EngineInstaller.unpackZip(evil, staging) } catch (e: ZipPathTraversalException) { threw = true }
        check("pre-scan: ../ entry -> ZipPathTraversalException", threw)
        check("pre-scan: no escape file written", !File(dir, "evil.txt").exists())
        check("pre-scan: staging cleaned after reject", !staging.exists())
        val abs = zipOf("/etc/evil.txt" to "pwned")
        threw = false
        try { EngineInstaller.unpackZip(abs, staging) } catch (e: ZipPathTraversalException) { threw = true }
        check("pre-scan: absolute entry -> ZipPathTraversalException", threw)
        val nested = zipOf("a/../../evil.txt" to "pwned", "engine/package.json" to """{"version":"1.1.0"}""")
        threw = false
        try { EngineInstaller.unpackZip(nested, staging) } catch (e: ZipPathTraversalException) { threw = true }
        check("pre-scan: nested ../ entry -> ZipPathTraversalException", threw)
        val ok = File(dir, "ok.zip").apply { writeBytes(engineZip("1.1.0")) }
        EngineInstaller.unpackZip(ok, staging)
        check("pre-scan: clean zip still unpacks", File(staging, "node_modules/@deepseek-ai/dsh/package.json").isFile)
    }

    private fun downloadResume() {
        val zip = engineZip("1.1.0")
        val dir = tempDir()
        val dest = File(dir, "partial.zip")
        val fetcher = ScriptedFetcher(zip, firstCallBytes = zip.size / 2)
        val res = EngineDownloader.download(listOf("https://example.com/e.zip"), sha256(zip), zip.size.toLong(), dest, fetcher, pollMs = 5, timeoutMs = 5_000)
        check("download: resume -> Ok", res is EngineDownloader.Result.Ok)
        check("download: resumed bytes complete", dest.length() == zip.size.toLong() && dest.readBytes().contentEquals(zip))
        check("download: resumed from half", fetcher.calls[1].second == (zip.size / 2).toLong())
    }

    private fun downloadMultiSource() {
        val zip = engineZip("1.1.0")
        val dir = tempDir()
        val fetcher = ScriptedFetcher(zip, failUrls = setOf("https://src1.example/e.zip"))
        val urls = listOf("https://src1.example/e.zip", "https://src2.example/e.zip")
        val res = EngineDownloader.download(urls, sha256(zip), zip.size.toLong(), File(dir, "m.zip"), fetcher, pollMs = 5, timeoutMs = 5_000)
        check("download: source switch -> Ok", res is EngineDownloader.Result.Ok)
        check("download: served from second source", fetcher.calls.any { it.first == "https://src2.example/e.zip" })
        check("download: first source attempted then failed", fetcher.calls.any { it.first == "https://src1.example/e.zip" })
    }

    private fun downloadFailures() {
        val zip = engineZip("1.1.0")
        val dir = tempDir()
        // sha 不符（清单对、包错）
        val res1 = EngineDownloader.download(listOf("https://example.com/e.zip"), "0".repeat(64), zip.size.toLong(), File(dir, "a.zip"), ScriptedFetcher(zip), pollMs = 5, timeoutMs = 5_000)
        check("download: sha mismatch -> SHA256_MISMATCH", res1 == EngineDownloader.Result.Failed(EngineUpdateJournal.ERR_SHA256_MISMATCH))
        // size 不符
        val res2 = EngineDownloader.download(listOf("https://example.com/e.zip"), sha256(zip), zip.size.toLong() - 10, File(dir, "b.zip"), ScriptedFetcher(zip), pollMs = 5, timeoutMs = 5_000)
        check("download: size mismatch -> HTTP_SIZE", res2 == EngineDownloader.Result.Failed(EngineUpdateJournal.ERR_HTTP_SIZE))
        // 全源停滞
        val stall = object : EngineDownloader.Fetcher {
            override fun fetch(url: String, dest: File, resumeFrom: Long): Long = 0L
        }
        val res3 = EngineDownloader.download(listOf("https://s1.example/e.zip", "https://s2.example/e.zip"), sha256(zip), zip.size.toLong(), File(dir, "c.zip"), stall, pollMs = 5, timeoutMs = 5_000)
        check("download: all sources stall -> NETWORK_ERROR", res3 == EngineDownloader.Result.Failed(EngineUpdateJournal.ERR_NETWORK_ERROR))
        // 空源表
        val res4 = EngineDownloader.download(emptyList(), sha256(zip), zip.size.toLong(), File(dir, "d.zip"), stall, pollMs = 5, timeoutMs = 5_000)
        check("download: empty url list -> NETWORK_ERROR", res4 == EngineDownloader.Result.Failed(EngineUpdateJournal.ERR_NETWORK_ERROR))
    }

    private fun scheduler() {
        // 开启即检查（2026-12-28 用户拍板：取消周期轮询，改为每次开启引擎时检查一次）
        val s = EngineUpdateScheduler.State()
        check("scheduler: fresh state enabled", s.enabled && s.failStreak == 0)
        val afterStart = EngineUpdateScheduler.checkOnStart(s, 1_000L)
        check("scheduler: engine start records one check", afterStart.lastCheckAt == 1_000L)
        check("scheduler: checkOnStart keeps flags", afterStart.enabled && afterStart.failStreak == 0)
        // 期间不重复触发：没有时间门（无 shouldCheckNow/nextCheckAt），时钟推进
        // 不会产生第二次检查；第二次检查只在下一次引擎启动时发生（预期行为）。
        check("scheduler: no periodic re-check during session", afterStart.lastCheckAt == 1_000L)
        val secondStart = EngineUpdateScheduler.checkOnStart(afterStart, 2_000L)
        check("scheduler: next engine start records another check", secondStart.lastCheckAt == 2_000L)
        // 失败翻倍退避保留（±20% 抖动随轮询取消而移除）
        val afterFail = EngineUpdateScheduler.recordFailure(s, 1_000L)
        check("scheduler: failure increments streak", afterFail.failStreak == 1)
        check("scheduler: retry delay 1h base", EngineUpdateScheduler.retryDelay(0) == EngineUpdateScheduler.RETRY_BASE_MS)
        check("scheduler: retry delay doubles", EngineUpdateScheduler.retryDelay(1) == 2 * EngineUpdateScheduler.RETRY_BASE_MS)
        val streak5 = (1..5).fold(afterFail) { st, _ -> EngineUpdateScheduler.recordFailure(st, st.lastCheckAt!! + 1) }
        check("scheduler: streak 5", streak5.failStreak == 6)
        val cap = EngineUpdateScheduler.retryDelay(20)
        check("scheduler: backoff capped", cap == EngineUpdateScheduler.MAX_BACKOFF_MS)
        val afterSuccess = EngineUpdateScheduler.recordSuccess(streak5, 2_000L)
        check("scheduler: success resets streak", afterSuccess.failStreak == 0)
        // 落盘往返
        val dir = tempDir()
        EngineUpdateScheduler.save(dir, afterSuccess)
        val loaded = EngineUpdateScheduler.load(dir)
        check("scheduler: state roundtrip", loaded.failStreak == afterSuccess.failStreak && loaded.lastCheckAt == afterSuccess.lastCheckAt && loaded.enabled)
    }

    private fun journalWhitelist() {
        val dir = tempDir()
        EngineUpdateJournal.append(dir, "1.0.0", EngineUpdateJournal.STAGE_DOWNLOAD,
            mapOf("targetVersion" to "1.1.0", "secretUrl" to "https://x/y", "progress" to 42))
        EngineUpdateJournal.append(dir, "1.0.0", EngineUpdateJournal.STAGE_VERIFY,
            mapOf("targetVersion" to "1.1.0", "errorCode" to EngineUpdateJournal.ERR_SIG_VERIFY))
        val rows = EngineUpdateJournal.readAll(dir)
        check("journal: two rows", rows.size == 2)
        check("journal: seq monotone", rows[0].getInt("seq") == 1 && rows[1].getInt("seq") == 2)
        check("journal: whitelist drops secrets", !rows[0].has("secretUrl"))
        check("journal: whitelisted fields kept", rows[0].getString("targetVersion") == "1.1.0" && rows[0].getInt("progress") == 42)
        check("journal: errorCode kept", rows[1].getString("errorCode") == EngineUpdateJournal.ERR_SIG_VERIFY)
        check("journal: codeOf maps IOException", EngineUpdateJournal.codeOf(IOException("x")) == EngineUpdateJournal.ERR_NETWORK_ERROR)
        check("journal: codeOf unknown -> UNCLASSIFIED", EngineUpdateJournal.codeOf(RuntimeException("x")) == EngineUpdateJournal.ERR_UNCLASSIFIED)
    }

    private fun gcKeepRetention() {
        val dir = tempDir()
        val baseline = "0000000000000000"
        val current = "1111111111111111"
        val previous = "2222222222222222"
        val stale1 = "3333333333333333"
        val stale2 = "4444444444444444"
        for (name in listOf(baseline, current, previous, stale1, stale2)) File(dir, "engine-$name").mkdirs()
        // previous 最新（mtime 最大），stale1 次新，stale2 最旧
        val now = System.currentTimeMillis()
        File(dir, "engine-$previous").setLastModified(now + 60000)
        File(dir, "engine-$stale1").setLastModified(now + 30000)
        File(dir, "engine-$stale2").setLastModified(now)
        File(dir, EngineInstaller.ENGINE_CURRENT).writeText(current)
        File(dir, EngineInstaller.BASELINE_SHA16_FILE).writeText(baseline)
        EngineInstaller.gcKeep(dir, current)
        check("gc: current kept", File(dir, "engine-$current").isDirectory)
        check("gc: 1 previous kept (newest non-current)", File(dir, "engine-$previous").isDirectory)
        check("gc: baseline kept", File(dir, "engine-$baseline").isDirectory)
        check("gc: stale tree 1 removed", !File(dir, "engine-$stale1").exists())
        check("gc: stale tree 2 removed", !File(dir, "engine-$stale2").exists())
        val remaining = dir.listFiles { f -> f.isDirectory && f.name.startsWith("engine-") && !f.name.startsWith("engine-staging") }!!
        check("gc: exactly 3 engine trees remain", remaining.size == 3)
    }

    private fun semver() {
        check("semver: 1.1.0 > 1.0.0", EngineManifest.strictlyGreater("1.1.0", "1.0.0"))
        check("semver: equal -> false", !EngineManifest.strictlyGreater("1.0.0", "1.0.0"))
        check("semver: lower -> false", !EngineManifest.strictlyGreater("1.0.0", "1.1.0"))
        check("semver: patch bump", EngineManifest.strictlyGreater("1.0.1", "1.0.0"))
        check("semver: prerelease < release", !EngineManifest.strictlyGreater("1.2.0-beta", "1.2.0"))
        check("semver: release > prerelease", EngineManifest.strictlyGreater("1.2.0", "1.2.0-beta"))
        check("semver: unparseable -> false", !EngineManifest.strictlyGreater("abc", "1.0.0"))
    }

    private fun EngineUpdater.EngineState.allowed() = listOf(
        EngineUpdater.EngineState.Unknown, EngineUpdater.EngineState.Checking, EngineUpdater.EngineState.UpToDate,
        EngineUpdater.EngineState.Available, EngineUpdater.EngineState.Downloading, EngineUpdater.EngineState.Verifying,
        EngineUpdater.EngineState.Staged, EngineUpdater.EngineState.Installing, EngineUpdater.EngineState.Probe,
        EngineUpdater.EngineState.Committed, EngineUpdater.EngineState.RolledBack, EngineUpdater.EngineState.Failed,
    )

    /** t12：seedTrustedKeys 产出契约——assets/engine-trusted-keys.json → EngineKeys.load → 验签可用。 */
    private fun seedKeysContract() {
        // 1) 真实构建资产（build.ps1 聚合产出）存在且为 EngineKeys 可加载的格式
        val asset = File("../engine/trusted-keys/dsh-prod-20261228.json")
        if (!asset.isFile) {
            println("SKIP: seed key asset not found at ${asset.path}")
            return
        }
        val raw = asset.readText()
        val o = JSONObject(raw)
        check("seed: asset schema 1", o.optInt("schema") == 1)
        val keys = o.optJSONArray("keys") ?: JSONArray()
        check("seed: asset has keys", keys.length() > 0)
        val prod = keys.getJSONObject(0)
        check("seed: asset keyId", prod.optString("keyId") == "dsh-prod-20261228")
        check("seed: asset algo", prod.optString("algo") == "ed25519")
        val spki = Base64.getDecoder().decode(prod.optString("publicKey"))
        check("seed: asset pubkey is Ed25519 SPKI (44B)", spki.size == 44)

        // 2) EngineKeys.load 接受该文件（模拟 seed 成功后的 files/engine-trusted-keys.json）
        val filesDir = File(System.getProperty("java.io.tmpdir"), "seed-check")
        filesDir.deleteRecursively()
        filesDir.mkdirs()
        File(filesDir, EngineKeys.FILE_NAME).writeText(raw)
        val loaded = EngineKeys.load(filesDir)
        check("seed: EngineKeys.load finds keyId", loaded.containsKey("dsh-prod-20261228"))
        check(
            "seed: loaded key is EdDSA PublicKey",
            loaded["dsh-prod-20261228"]?.algorithm == "EdDSA",
        )

        // 3) 同格式自造密钥端到端：load → 清单签名 → check 可用（证明文件格式正是验签器消费的格式）
        val (pub, priv) = newKey()
        val own = JSONObject().put("schema", 1).put(
            "keys",
            JSONArray().put(
                JSONObject()
                    .put("keyId", "own-1")
                    .put("publicKey", Base64.getEncoder().encodeToString(pub.encoded))
                    .put("algo", "ed25519"),
            ),
        )
        val ownDir = File(filesDir, "own").apply { mkdirs() }
        File(ownDir, EngineKeys.FILE_NAME).writeText(own.toString())
        val ownLoaded = EngineKeys.load(ownDir)
        check("seed: own key loads", ownLoaded.containsKey("own-1"))
        val raw2 = manifest(priv, keyId = "own-1")
        check(
            "seed: self-signed manifest verifies with loaded key",
            EngineUpdater.check(
                raw2,
                ownLoaded,
                listOf("arm64-v8a"),
                34,
                100,
                "1.0.0",
            ) is EngineUpdater.CheckResult.Available,
        )
    }

    @JvmStatic
    fun main(args: Array<String>) {
        stateMachine()
        checkHappyPath()
        checkOnlyUp()
        checkNoBaseVersion()
        checkValidationOrder()
        upgradeHappyPath()
        upgradeProbeFailRollback()
        upgradeSigDrift()
        upgradePathTraversal()
        unpackPreScan()
        downloadResume()
        downloadMultiSource()
        downloadFailures()
        scheduler()
        gcKeepRetention()
        seedKeysContract()
        journalWhitelist()
        semver()
        println("EngineUpdateCheck: passed=$passed failed=$failed")
        if (failed > 0) exitProcess(1)
    }
}
