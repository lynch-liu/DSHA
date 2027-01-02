package com.dsh.shell

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.PublicKey

/**
 * M3 引擎升级 · 状态机 + 编排（PRD §7.2）。
 *
 * 状态序列：Unknown -> Checking -> UpToDate | Available(version)
 *   -> Downloading(断点续传) -> Verifying(sha256+ed25519) -> Staged
 *   -> Installing(解压 engine/<sha16>/，写 .installed) -> Probe
 *   -> Committed(切换 current 指针) | RolledBack(删除新目录，保留 lastError)
 * 任意态 -> Failed(reason) -> UI 提供「重试 / 换源 / 查看日志 / 反馈」。
 *
 * 硬规则（PRD §7.5）：只升不降（semver 严格大于）；下载+安装双确认由 UI 层把闸
 * （本状态机的 download/install 只在确认后进入）；失败翻倍退避见
 * [EngineUpdateScheduler]；白名单日志见 [EngineUpdateJournal]。
 *
 * 本对象核心路径无 Android 运行时依赖（Context 仅 [ServiceEngineProbe] 与
 * [fetchManifest] 使用），fixture 单测注入假 fetcher / 假 probe 即可全分支覆盖。
 */
object EngineUpdater {
    private const val TAG = "EngineUpdater"

    enum class EngineState {
        Unknown, Checking, UpToDate, Available, Downloading, Verifying, Staged,
        Installing, Probe, Committed, RolledBack, Failed,
    }

    private val ALLOWED: Map<EngineState, Set<EngineState>> = mapOf(
        EngineState.Unknown to setOf(EngineState.Checking),
        EngineState.Checking to setOf(EngineState.UpToDate, EngineState.Available, EngineState.Failed),
        EngineState.Available to setOf(EngineState.Downloading, EngineState.Failed),
        EngineState.Downloading to setOf(EngineState.Verifying, EngineState.Failed),
        EngineState.Verifying to setOf(EngineState.Staged, EngineState.Failed),
        EngineState.Staged to setOf(EngineState.Installing, EngineState.Failed),
        EngineState.Installing to setOf(EngineState.Probe, EngineState.Failed),
        EngineState.Probe to setOf(EngineState.Committed, EngineState.RolledBack, EngineState.Failed),
        EngineState.RolledBack to setOf(EngineState.Failed),
    )

    fun canTransition(from: EngineState, to: EngineState): Boolean =
        ALLOWED[from]?.contains(to) == true

    /** 探针抽象：真机实现起一次引擎等 android/host/ready + HTTP 探活；单测注入假实现。 */
    fun interface EngineProbe {
        fun probe(filesDir: File): ProbeResult
    }

    /** 探针结果：ok + 可读原因（白名单内短句，UI 直接展示；不含原文/URL）。 */
    data class ProbeResult(val ok: Boolean, val reason: String) {
        companion object {
            val OK = ProbeResult(true, "engine ready")
        }
    }

    data class UpdateInfo(val manifest: EngineManifest.Manifest, val sha16: String)

    open class CheckResult {
        object UpToDate : CheckResult()
        data class Available(val info: UpdateInfo) : CheckResult()
        object NoBaseVersion : CheckResult()
        object AutoCheckOff : CheckResult()
        data class Failed(val code: String) : CheckResult()
    }

    open class UpgradeResult {
        object Committed : UpgradeResult()
        data class RolledBack(val code: String, val reason: String) : UpgradeResult()
        data class Failed(val code: String) : UpgradeResult()
    }

    // ---- 检查（自动检查只到这里：静默查清单，绝不下载）----

    /**
     * 解析 + 清单级校验 + 只升不降比较。纯函数。
     * @param currentEngineVersion 本机引擎版本（无法确定传 null -> NoBaseVersion）
     */
    fun check(
        rawManifest: String,
        trustedKeys: Map<String, PublicKey>,
        deviceAbis: List<String>,
        deviceSdkInt: Int,
        shellVersionCode: Int,
        currentEngineVersion: String?,
    ): CheckResult {
        val parsed = EngineManifest.parse(rawManifest)
            ?: return CheckResult.Failed(EngineUpdateJournal.ERR_MANIFEST_FORMAT)
        val validated = EngineManifest.validate(
            parsed, trustedKeys, deviceAbis, deviceSdkInt, shellVersionCode,
        )
        if (validated is EngineManifest.CheckResult.Rejected) return CheckResult.Failed(validated.code)
        val m = (validated as EngineManifest.CheckResult.Ok).manifest
        if (currentEngineVersion.isNullOrBlank()) return CheckResult.NoBaseVersion
        if (!EngineManifest.strictlyGreater(m.engine.version, currentEngineVersion)) {
            Log.i(TAG, "only-up: manifest=${m.engine.version} current=$currentEngineVersion -> no update")
            return CheckResult.UpToDate
        }
        val sha16 = m.zip.sha256.substring(0, 16)
        Log.i(TAG, "update available: ${m.engine.version} (sha16=$sha16) channel=${m.channel}")
        return CheckResult.Available(UpdateInfo(m, sha16))
    }

    /** 设备侧：HTTP 拉清单原文（仅此一步，自动检查不下载）。 */
    fun fetchManifest(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", "DSHA-Android/1.0")
            instanceFollowRedirects = true
        }
        conn.inputStream.bufferedReader().use { it.readText() }
    }.onFailure { Log.e(TAG, "manifest fetch FAILED: ${it.message}") }.getOrNull()

    /**
     * 每次开启引擎时自动检查一次（PRD §7.5 硬规则 3「开启即检查」，2026-12-28 用户拍板：
     * 取消周期轮询）。只查清单，绝不下载；检查结果落盘 [EngineUpdateScheduler]
     * （enabled=false 时跳过）。失败返回 [CheckResult.Failed]（固定错误码，
     * 可读原因由调用方按 code 展示；白名单日志见 [EngineUpdateJournal]）。
     */
    fun autoCheckOnEngineStart(
        filesDir: File,
        manifestUrl: String,
        trustedKeys: Map<String, PublicKey>,
        deviceAbis: List<String>,
        deviceSdkInt: Int,
        shellVersionCode: Int,
        engineVersion: String?,
    ): CheckResult {
        val state = EngineUpdateScheduler.load(filesDir)
        if (!state.enabled) {
            Log.i(TAG, "auto check on engine start skipped: disabled by user")
            return CheckResult.AutoCheckOff
        }
        if (manifestUrl.contains(".dsh.example/")) {
            Log.i(TAG, "auto check on engine start skipped: placeholder manifest URL")
            return CheckResult.AutoCheckOff
        }
        val marked = EngineUpdateScheduler.checkOnStart(state)
        val raw = fetchManifest(manifestUrl)
        if (raw == null) {
            EngineUpdateScheduler.save(filesDir, EngineUpdateScheduler.recordFailure(marked))
            Log.w(TAG, "auto check on engine start: manifest fetch failed")
            return CheckResult.Failed(EngineUpdateJournal.ERR_NETWORK_ERROR)
        }
        val result = check(raw, trustedKeys, deviceAbis, deviceSdkInt, shellVersionCode, engineVersion)
        EngineUpdateScheduler.save(filesDir, EngineUpdateScheduler.recordSuccess(marked))
        return result
    }

    // ---- 升级主流程（下载 + 安装双确认之后由 UI 触发）----

    /**
     * 全链路：Downloading -> Verifying -> Staged -> Installing -> Probe -> Committed。
     * 任何一步失败：不切 current，返回 [UpgradeResult.Failed]；探针失败回滚。
     */
    fun upgrade(
        filesDir: File,
        info: UpdateInfo,
        trustedKeys: Map<String, PublicKey>,
        fetcher: EngineDownloader.Fetcher,
        probe: EngineProbe,
        engineVersion: String,
        onState: (EngineState) -> Unit = {},
        onProgress: (Long) -> Unit = {},
    ): UpgradeResult {
        val m = info.manifest
        val zipFile = File(filesDir, "engine-update/${info.sha16}.zip")

        // Downloading（断点续传 + 多源竞速）
        if (!transition(EngineState.Available, EngineState.Downloading, onState)) return UpgradeResult.Failed(EngineUpdateJournal.ERR_CANCELLED)
        EngineUpdateJournal.append(filesDir, engineVersion, EngineUpdateJournal.STAGE_DOWNLOAD,
            mapOf("targetVersion" to m.engine.version, "channel" to m.channel))
        val dl = EngineDownloader.download(m.zip.urls, m.zip.sha256, m.zip.size, zipFile, fetcher, onProgress)
        if (dl is EngineDownloader.Result.Failed) {
            journalFailure(filesDir, engineVersion, EngineUpdateJournal.STAGE_DOWNLOAD, dl.code, m.engine.version)
            return fail(EngineState.Downloading, dl.code, onState)
        }

        // Verifying（sha256 已由下载器终检；此处复验签名，防清单与包脱节）
        if (!transition(EngineState.Downloading, EngineState.Verifying, onState)) return UpgradeResult.Failed(EngineUpdateJournal.ERR_CANCELLED)
        EngineUpdateJournal.append(filesDir, engineVersion, EngineUpdateJournal.STAGE_VERIFY,
            mapOf("targetVersion" to m.engine.version, "bytes" to (dl as EngineDownloader.Result.Ok).bytes))
        val canonical = EngineManifest.canonicalWithoutSig(m)
        val key = trustedKeys[m.sig.keyId]
        val sigOk = key != null && EngineManifest.verifyEd25519(canonical, m.sig.value, key)
        if (!sigOk) {
            zipFile.delete()
            journalFailure(filesDir, engineVersion, EngineUpdateJournal.STAGE_VERIFY, EngineUpdateJournal.ERR_SIG_VERIFY, m.engine.version)
            return fail(EngineState.Verifying, EngineUpdateJournal.ERR_SIG_VERIFY, onState)
        }
        if (EngineDownloader.sha256OfFile(zipFile) != m.zip.sha256) {
            zipFile.delete()
            journalFailure(filesDir, engineVersion, EngineUpdateJournal.STAGE_VERIFY, EngineUpdateJournal.ERR_SHA256_MISMATCH, m.engine.version)
            return fail(EngineState.Verifying, EngineUpdateJournal.ERR_SHA256_MISMATCH, onState)
        }

        // Staged（包就绪）——单独状态：下载+校验完成、尚未动磁盘引擎树
        if (!transition(EngineState.Verifying, EngineState.Staged, onState)) return UpgradeResult.Failed(EngineUpdateJournal.ERR_CANCELLED)

        // Installing（解压 staging + .installed + 原子提交 + current 指针）
        if (!transition(EngineState.Staged, EngineState.Installing, onState)) return UpgradeResult.Failed(EngineUpdateJournal.ERR_CANCELLED)
        EngineUpdateJournal.append(filesDir, engineVersion, EngineUpdateJournal.STAGE_INSTALL,
            mapOf("targetVersion" to m.engine.version))
        val oldCurrent = EngineInstaller.currentOrBaselineSha16(filesDir)
        val staging = File(filesDir, "engine-staging/${info.sha16}")
        val unpackError = runCatching { EngineInstaller.unpackZip(zipFile, staging) }.exceptionOrNull()
        if (unpackError != null) {
            staging.deleteRecursively()
            File(filesDir, "engine-staging").takeIf { f -> f.isDirectory && f.listFiles()?.isEmpty() == true }?.delete()
            zipFile.delete()
            val code = if (unpackError is ZipPathTraversalException) EngineUpdateJournal.ERR_PATH_TRAVERSAL else EngineUpdateJournal.ERR_INSTALL
            journalFailure(filesDir, engineVersion, EngineUpdateJournal.STAGE_INSTALL, code, m.engine.version)
            return fail(EngineState.Installing, code, onState)
        }
        val committed = EngineInstaller.commitEngineTree(filesDir, staging, info.sha16)
        if (committed == null) {
            staging.deleteRecursively()
            File(filesDir, "engine-staging").takeIf { f -> f.isDirectory && f.listFiles()?.isEmpty() == true }?.delete()
            zipFile.delete()
            journalFailure(filesDir, engineVersion, EngineUpdateJournal.STAGE_INSTALL, EngineUpdateJournal.ERR_INSTALL, m.engine.version)
            return fail(EngineState.Installing, EngineUpdateJournal.ERR_INSTALL, onState)
        }

        // Probe（起一次引擎等 android/host/ready；失败回滚）
        if (!transition(EngineState.Installing, EngineState.Probe, onState)) return UpgradeResult.Failed(EngineUpdateJournal.ERR_CANCELLED)
        EngineUpdateJournal.append(filesDir, engineVersion, EngineUpdateJournal.STAGE_PROBE,
            mapOf("targetVersion" to m.engine.version))
        val probeResult = probe.probe(filesDir)
        if (!probeResult.ok) {
            Log.e(TAG, "probe failed reason=${probeResult.reason}")
            rollback(filesDir, info.sha16, oldCurrent, m.engine.version, engineVersion, onState)
            return UpgradeResult.RolledBack(EngineUpdateJournal.ERR_PROBE, "探针失败：${probeResult.reason}")
        }

        // 提交：current 指针切到新 sha16（symlink 失败仅告警，与首装口径一致）
        EngineInstaller.markOtaEngine(filesDir, info.sha16)
        EngineInstaller.writeCurrent(filesDir, info.sha16)
        transition(EngineState.Probe, EngineState.Committed, onState)
        Log.i(TAG, "upgrade committed: ${m.engine.version} (engine-${info.sha16})")
        EngineUpdateJournal.append(filesDir, m.engine.version, EngineUpdateJournal.STAGE_INSTALL,
            mapOf("targetVersion" to m.engine.version, "op" to "commit"))
        return UpgradeResult.Committed
    }

    /**
     * 暂存包直装（UI 双确认第 2 次后；zip 已下载+校验过，免重下）：
     * Staged -> Installing（commit 已解包树）-> Probe -> Committed | RolledBack。
     * 探针失败自动回滚旧版（oldCurrent 取 current/受保护基线，PRD FR-UPG-3）。
     */
    fun upgradeStaged(
        filesDir: File,
        info: UpdateInfo,
        stagedTree: File,
        probe: EngineProbe,
        engineVersion: String,
        onState: (EngineState) -> Unit = {},
    ): UpgradeResult {
        val m = info.manifest
        val oldCurrent = EngineInstaller.currentOrBaselineSha16(filesDir)
        if (!transition(EngineState.Staged, EngineState.Installing, onState)) {
            return UpgradeResult.Failed(EngineUpdateJournal.ERR_CANCELLED)
        }
        EngineUpdateJournal.append(filesDir, engineVersion, EngineUpdateJournal.STAGE_INSTALL,
            mapOf("targetVersion" to m.engine.version))
        val committed = EngineInstaller.commitEngineTree(filesDir, stagedTree, info.sha16)
        if (committed == null) {
            stagedTree.deleteRecursively()
            File(filesDir, "engine-staging").takeIf { f -> f.isDirectory && f.listFiles()?.isEmpty() == true }?.delete()
            journalFailure(filesDir, engineVersion, EngineUpdateJournal.STAGE_INSTALL, EngineUpdateJournal.ERR_INSTALL, m.engine.version)
            return fail(EngineState.Installing, EngineUpdateJournal.ERR_INSTALL, onState)
        }
        if (!transition(EngineState.Installing, EngineState.Probe, onState)) {
            return UpgradeResult.Failed(EngineUpdateJournal.ERR_CANCELLED)
        }
        EngineUpdateJournal.append(filesDir, engineVersion, EngineUpdateJournal.STAGE_PROBE,
            mapOf("targetVersion" to m.engine.version))
        val probeResult = probe.probe(filesDir)
        if (!probeResult.ok) {
            Log.e(TAG, "probe failed reason=${probeResult.reason}")
            rollback(filesDir, info.sha16, oldCurrent, m.engine.version, engineVersion, onState)
            return UpgradeResult.RolledBack(EngineUpdateJournal.ERR_PROBE, "探针失败：${probeResult.reason}")
        }
        EngineInstaller.markOtaEngine(filesDir, info.sha16)
        EngineInstaller.writeCurrent(filesDir, info.sha16)
        transition(EngineState.Probe, EngineState.Committed, onState)
        EngineUpdateJournal.append(filesDir, m.engine.version, EngineUpdateJournal.STAGE_INSTALL,
            mapOf("targetVersion" to m.engine.version, "op" to "commit"))
        return UpgradeResult.Committed
    }

    /** 探针失败回滚：删新目录，current 指回旧 sha16，旧版本继续可用（PRD FR-UPG-3）。 */
    private fun rollback(
        filesDir: File, newSha16: String, oldCurrent: String?,
        targetVersion: String, engineVersion: String, onState: (EngineState) -> Unit,
    ) {
        transition(EngineState.Probe, EngineState.RolledBack, onState)
        File(filesDir, "engine-$newSha16").deleteRecursively()
        oldCurrent?.let { EngineInstaller.restoreCurrent(filesDir, it) }
        EngineInstaller.gcKeep(filesDir, oldCurrent ?: newSha16)
        EngineUpdateJournal.append(filesDir, engineVersion, EngineUpdateJournal.STAGE_ROLLBACK,
            mapOf("targetVersion" to targetVersion, "op" to "probe-failed"))
        Log.e(TAG, "probe failed -> rolled back to $oldCurrent; new tree removed")
    }

    private fun fail(from: EngineState, code: String, onState: (EngineState) -> Unit): UpgradeResult {
        transition(from, EngineState.Failed, onState)
        return UpgradeResult.Failed(code)
    }

    private fun transition(from: EngineState, to: EngineState, onState: (EngineState) -> Unit): Boolean {
        if (!canTransition(from, to)) {
            Log.e(TAG, "illegal transition $from -> $to")
            return false
        }
        onState(to)
        return true
    }

    private fun journalFailure(filesDir: File, engineVersion: String, stage: String, code: String, target: String) {
        EngineUpdateJournal.append(filesDir, engineVersion, stage, mapOf("targetVersion" to target, "errorCode" to code))
    }


    // ---- 设备侧环境（真机路径；单测不调用）----

    /** 本机引擎版本：installed 树 dsh 包 version；无则 null（Unknown 口径）。 */
    fun currentEngineVersion(filesDir: File): String? = runCatching {
        val pkg = File(File(filesDir, "engine"), "node_modules/@deepseek-ai/dsh/package.json")
        if (!pkg.isFile) return null
        JSONObject(pkg.readText()).optString("version").takeIf { it.isNotEmpty() }
    }.getOrNull()

    /**
     * 真机探针（t5）：起引擎服务，等 ACTION_LISTEN 广播（60s）→ 再对
     * entryUrl 做一次 HTTP 探活（3s，端口/token 就绪才算过）。超时、崩溃、
     * HTTP 不通都判失败并给出可读原因（UI 展示，日志只记错误码）。
     */
    class ServiceEngineProbe(private val context: Context) : EngineProbe {
        private val timeoutMs = 60_000L
        override fun probe(filesDir: File): ProbeResult = runCatching {
            Log.i("SIG-PROBE", "probe start")
            val ready = java.util.concurrent.CountDownLatch(1)
            var entryUrl: String? = null
            // t80 口径：同进程动态 receiver 在 API 34+ 需 RECEIVER_* 标志，且隐式
            // 自广播同进程不派发；走 EngineService 的进程内 UI 观察者（与 Activity 同链路）。
            val observer: (String, String?) -> Unit = { action, value ->
                Log.i("SIG-PROBE", "observer action=$action")
                if (action == EngineService.ACTION_LISTEN) {
                    entryUrl = value
                    Log.i("SIG-PROBE", "listen received url=$value")
                    ready.countDown()
                }
            }
            EngineService.addUiObserver(observer)
            try {
                context.startService(Intent(context, EngineService::class.java))
                Log.i("SIG-PROBE", "startService returned")
                if (!ready.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    Log.e("SIG-PROBE", "listen timeout after ${timeoutMs}ms")
                    return@runCatching ProbeResult(false, "引擎 ${timeoutMs / 1000}s 内未就绪（listen 超时）")
                }
                val url = entryUrl
                if (url.isNullOrBlank()) {
                    Log.e("SIG-PROBE", "listen arrived but entryUrl blank")
                    return ProbeResult(false, "listen 已到但缺 entryUrl")
                }
                return httpReady(url)
            } finally {
                EngineService.removeUiObserver(observer)
            }
        }.getOrElse {
            Log.e("SIG-PROBE", "probe outer failed: ${it.javaClass.simpleName}: ${it.message}")
            ProbeResult(false, "探针异常：${it.javaClass.simpleName}")
        }

        /** HTTP GET entryUrl：拿到 HTTP 状态行（任意码，含 401）即端口/token 就绪。 */
        private fun httpReady(entryUrl: String): ProbeResult = runCatching {
            Log.i("SIG-PROBE", "httpReady $entryUrl")
            val conn = (URL(entryUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3_000
                readTimeout = 3_000
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Connection", "close")
            }
            val code = conn.responseCode
            Log.i("SIG-PROBE", "http code=$code")
            ProbeResult.OK
        }.getOrElse {
            Log.e("SIG-PROBE", "http failed: ${it.javaClass.simpleName}: ${it.message}")
            ProbeResult(false, "引擎 HTTP 探活失败（端口/token 未就绪）")
        }
    }
}
