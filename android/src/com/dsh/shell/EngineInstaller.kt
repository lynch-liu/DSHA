package com.dsh.shell

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlin.system.measureTimeMillis
import org.json.JSONArray
import org.json.JSONObject

/**
 * T103 引擎服务 · 首次装载状态机（定稿 D2 口径，D-3=A 内嵌）。
 *
 * 序列：assets/engine/engine.zip -> sha256 -> sha16
 *   staging = files/engine-staging/<sha16>/ 逐文件解包 + fsync
 *   -> .installed 最后写 -> 整树 rename 到 files/engine-<sha16>/
 *   -> current 指针文件（tmp+fsync+rename，files/engine-current）
 *   -> symlink files/engine -> files/engine-<sha16>
 *   -> GC 保留 current + 1 份 previous + 受保护基线
 *
 * 与 t103 原型（spike/tools/t103-install）同口径：rename 失败回滚 staging；
 * 安装进程被杀（ActivityManager 自动重启）由「current 缺失但 staging 残留」自愈。
 */
object EngineInstaller {
    private const val TAG = "EngineInstaller"
    const val ASSETS_ZIP = "engine/engine.zip"
    const val ENGINE_CURRENT = "engine-current"
    /** t5：APK 内嵌 assets 载荷的 sha16 落盘标记（受保护基线）。GC 永不清它，
     *  current 读失败时回落它，避免每次都重解 170MB 载荷。 */
    const val BASELINE_SHA16_FILE = "engine-baseline-sha16"
    /** OTA 引擎树内标记文件：区分「用户经 EngineUpdater 升级的 OTA 引擎」与「旧版 APK 出厂基线」。 */
    const val OTA_MARKER = ".ota-installed"

    /** t74：home 模板增量同步清单（DSH_HOME 根；壳层所有，dotfile 引擎不读）。 */
    private const val HOME_SYNC_MANIFEST = ".home-sync"
    private const val PROFILE_REL = "profiles/dsh-mobile"

    /**
     * t82: set after the bundled default plugins have been seeded into an existing
     * device profile. From then on its manifest, lockfile and node_modules belong
     * to the user/runtime; later boots and engine upgrades must not reset them.
     */
    private const val PREINSTALL_MARKER = ".preinstalled-plugins-v1"

    /**
     * t74：不同步回灌的引擎运行期拥有文件/用户数据目录。
     * cordis.yml 由 loadProfileDirectory/migrateCuaBundle 运行期改写（T101-prep 实测），
     * engine-stdout.log 是 t70 tee 日志；sessions/logs/cache/history 是用户数据。
     */
    private val HOME_SYNC_SKIP_BASENAMES = setOf("cordis.yml", "engine-stdout.log")
    private val HOME_SYNC_SKIP_DIRS = setOf("sessions", "logs", "cache", "history")
    /**
     * BUG-PERSIST-1：DSH 0.4 的全部用户设置（深浅色/主题/语言/模型/插件开关）由 ConfigEditor
     * 写入 profiles/dsh-mobile/cordis.patch.yml——它是用户文件，绝不能按模板哈希整份回灌
     * （旧口径每次启动把设置打回出厂）。壳层必需条目由 [seedProfilePatch] 无损补齐。
     */
    private const val PROFILE_PATCH_REL = "$PROFILE_REL/cordis.patch.yml"
    private val HOME_SYNC_RUNTIME_OWNED_FILES = setOf("$PROFILE_REL/package.json", "$PROFILE_REL/pnpm-lock.yaml")
    private val HOME_SYNC_RUNTIME_OWNED_PREFIXES = listOf("$PROFILE_REL/node_modules/")

    /** @return 已装载引擎目录 files/engine/<sha16>/（symlink 目标）；失败返回 null。 */
    fun ensure(context: Context): File? {
        val filesDir = context.filesDir
        // M4.3 proot 运行时：首次解压 proot 二进制 + rootfs（幂等，marker 守卫）。
        ProotRuntime.ensure(context, filesDir)
        // 生产发布密钥种子：受信表缺失时从 APK assets 写入（清单验签按 keyId 取钥）。
        seedTrustedKeys(context, filesDir)
        // t29 修复：必须比对 APK 内 engine.zip 的 sha16 与 current——只信 current
        // 会让新 APK 的新载荷永远不装（实测：7880d236 载荷装了却仍跑旧树 59051552）。
        val assetSha16 = try {
            assetSha256(context).substring(0, 16)
        } catch (e: Exception) {
            Log.e(TAG, "read asset sha FAILED: ${e.message}")
            return null
        }
        val current = readCurrent(filesDir)
        val engineDir = current?.let { File(filesDir, "engine-$it") }
        val currentDirOk = engineDir != null && engineDir.isDirectory && File(engineDir!!, ".installed").isFile
        val baselineDirOk = baselineTree(filesDir, assetSha16) != null
        val recordedBaseline = baselineSha16(filesDir)
        val currentIsOta = current != null && (
            (recordedBaseline != null && current != recordedBaseline) ||
                isOtaEngine(filesDir, current)
        )
        when (decideEnsure(current, assetSha16, currentDirOk, baselineDirOk, recordedBaseline, currentIsOta)) {
            EnsureDecision.KEEP_CURRENT -> {
                if (current != assetSha16) {
                    // t5：用户经「引擎更新」(OTA) 装的引擎不被 App 更新静默降级。
                    Log.i(TAG, "payload changed: current=$current (OTA=$currentIsOta, baseline=$recordedBaseline) asset=$assetSha16 -> keep OTA engine")
                } else if (recordedBaseline == null && !currentIsOta) {
                    // 旧版 APK 首次切入本逻辑且载荷已同 sha：补记出厂基线，供后续覆盖升级识别。
                    runCatching { File(filesDir, BASELINE_SHA16_FILE).writeText(assetSha16) }
                }
                repointSymlink(filesDir, engineDir!!)
                seedProfilePatch(filesDir, engineDir!!)
                refreshBundledAndroidPlugins(context, filesDir)
                return File(filesDir, "engine").canonicalFile
            }
            EnsureDecision.FALLBACK_BASELINE -> {
                val baseline = baselineTree(filesDir, assetSha16)!!
                Log.i(TAG, "current=${current ?: "none"} (baseline=$recordedBaseline) -> baseline $assetSha16")
                repointSymlink(filesDir, baseline)
                seedProfilePatch(filesDir, baseline)
                refreshBundledAndroidPlugins(context, filesDir)
                writeCurrent(filesDir, assetSha16)
                File(filesDir, BASELINE_SHA16_FILE).writeText(assetSha16)
                return File(filesDir, "engine").canonicalFile
            }
            EnsureDecision.REINSTALL_FROM_ASSETS -> {
                Log.i(TAG, "current=$current (ok=$currentDirOk, baseline=$recordedBaseline) -> install asset $assetSha16")
                return install(context, filesDir, assetSha16)
            }
        }
    }

    /** t5：ensure 决策（纯函数，可测）。 */
    enum class EnsureDecision { KEEP_CURRENT, FALLBACK_BASELINE, REINSTALL_FROM_ASSETS }

    /**
     * - current 有效且是 OTA 引擎（≠ 登记的出厂基线）→ 保留（App 更新不降级 OTA 引擎）。
     * - BUG-UPGRADE-1：current 就是旧 APK 的出厂基线、而新 APK 载荷不同 → 换上新基线
     *   （旧口径一律 KEEP_CURRENT，覆盖安装新 APK 后仍跑旧引擎，新补丁永不生效——一加实测
     *   shell-final 安装后仍运行 engine-af1b80505b7b463a 触发 link EACCES）。用户数据在 dsh-home，不受影响。
     * - 历史旧版无 engine-baseline-sha16 且无 OTA 标记/提交记录（recordedBaselineSha16 == null && !currentIsOta）
     *   → 同样识别为旧出厂基线并平滑升级到新 APK 载荷。
     * - current 缺失/失效 → 有基线树回落基线，否则从 assets 重装。
     * 4-arg 兼容签名（EngineRealPackageE2E 契约）沿用保守口径（currentIsOta = true）。
     */
    fun decideEnsure(
        current: String?,
        assetSha16: String?,
        currentDirOk: Boolean,
        baselineDirOk: Boolean,
    ): EnsureDecision = decideEnsure(current, assetSha16, currentDirOk, baselineDirOk, null, true)

    fun decideEnsure(
        current: String?,
        assetSha16: String?,
        currentDirOk: Boolean,
        baselineDirOk: Boolean,
        recordedBaselineSha16: String?,
    ): EnsureDecision = decideEnsure(
        current,
        assetSha16,
        currentDirOk,
        baselineDirOk,
        recordedBaselineSha16,
        currentIsOta = recordedBaselineSha16 != null && current != null && current != recordedBaselineSha16,
    )

    fun decideEnsure(
        current: String?,
        assetSha16: String?,
        currentDirOk: Boolean,
        baselineDirOk: Boolean,
        recordedBaselineSha16: String?,
        currentIsOta: Boolean,
    ): EnsureDecision = when {
        current != null && currentDirOk && assetSha16 != null && current != assetSha16 &&
            !currentIsOta && (recordedBaselineSha16 == null || current == recordedBaselineSha16) ->
            if (baselineDirOk) EnsureDecision.FALLBACK_BASELINE else EnsureDecision.REINSTALL_FROM_ASSETS
        current != null && currentDirOk -> EnsureDecision.KEEP_CURRENT
        baselineDirOk -> EnsureDecision.FALLBACK_BASELINE
        else -> EnsureDecision.REINSTALL_FROM_ASSETS
    }

    /** OTA 提交成功后打标记，即使设备缺失 baseline 文件也能可靠识别 OTA 引擎不被降级。 */
    fun markOtaEngine(filesDir: File, sha16: String) {
        val dir = File(filesDir, "engine-$sha16")
        if (dir.isDirectory) {
            runCatching { File(dir, OTA_MARKER).writeText("$sha16 ${System.currentTimeMillis()}\n") }
        }
    }

    /** 判断指定 sha16 是否为 OTA 升级引擎（.ota-installed 标记，或无基线登记时的 OTA 提交日志）。 */
    fun isOtaEngine(filesDir: File, sha16: String?): Boolean {
        if (sha16.isNullOrBlank()) return false
        if (File(filesDir, "engine-$sha16/$OTA_MARKER").isFile) return true
        val baseline = baselineSha16(filesDir)
        if (baseline != null) return sha16 != baseline
        val journal = File(filesDir, "engine-update-journal.jsonl")
        if (!journal.isFile) return false
        return runCatching {
            journal.readLines().any { line ->
                val t = line.trim()
                if (t.isEmpty()) return@any false
                val obj = JSONObject(t)
                obj.optString("stage") == "install" && obj.optString("op") == "commit"
            }
        }.getOrDefault(false)
    }

    /**
     * 受信发布密钥种子（生产发布密钥 dsh-prod-20261228）：APK assets/engine-trusted-keys.json
     * -> files/engine-trusted-keys.json（文件缺失才写；已存在的 keyId 不被覆盖）。
     * EngineKeys.load 按 sig.keyId 取钥；缺失即 KEY_UNKNOWN 拒绝，绝不放宽。
     */
    fun seedTrustedKeys(context: Context, filesDir: File) {
        val target = File(filesDir, EngineKeys.FILE_NAME)
        if (target.isFile) return
        runCatching {
            val raw = context.assets.open("engine/engine-trusted-keys.json").bufferedReader().use { it.readText() }
            val incoming = JSONObject(raw).optJSONArray("keys") ?: return
            val byId = LinkedHashMap<String, JSONObject>()
            for (i in 0 until incoming.length()) {
                val e = incoming.getJSONObject(i)
                byId.putIfAbsent(e.optString("keyId"), e)
            }
            val merged = JSONObject()
            merged.put("schema", 1)
            merged.put("keys", JSONArray(byId.values.map { it }))
            File(filesDir, EngineKeys.FILE_NAME).writeText(merged.toString())
            Log.i(TAG, "trusted keys seeded: ${byId.keys}")
        }.onFailure { Log.e(TAG, "seed trusted keys FAILED: ${it.message}") }
    }

    /** Stream the APK asset: the bundled engine is far larger than the process heap limit. */
    private fun assetSha256(context: Context): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        BufferedInputStream(context.assets.open(ASSETS_ZIP), 64 * 1024).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun install(context: Context, filesDir: File, assetSha16: String? = null): File? {
        val t = measureTimeMillis {
            val sha256 = assetSha256(context)
            val sha16 = sha256.substring(0, 16)
            if (assetSha16 != null && assetSha16 != sha16) {
                Log.e(TAG, "asset sha mismatch during install: expected=$assetSha16 got=$sha16")
                return null
            }
            Log.i(TAG, "engine.zip sha256=$sha256 sha16=$sha16")

            val staging = File(filesDir, "engine-staging/$sha16").apply { mkdirs() }
            // 自愈：残留 staging 从上次被杀的安装重来
            staging.deleteRecursively()
            staging.mkdirs()

            val t0 = System.currentTimeMillis()
            ZipInputStream(BufferedInputStream(context.assets.open(ASSETS_ZIP), 64 * 1024)).use { zin ->
                var entry = zin.nextEntry
                var count = 0
                while (entry != null) {
                    val out = File(staging, entry.name)
                    if (entry.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { fos ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = zin.read(buf)
                                if (n < 0) break
                                fos.write(buf, 0, n)
                            }
                        }
                        // 无逐文件 fsync（t29 实测）：本机 f2fs 上 16.6k 条目逐文件
                        // fsync 实测 ~28 files/s 且两次在 ~5k 条目处整进程 D 态卡死
                        // （wchan=0、CPU 零推进、磁盘仍有 178G 空闲）。原子性由
                        // .installed 最后写 + rename 保证（D-2 口径：不一致即重装，
                        // 引擎树可从 APK 重新解包）。大文件（libnode.so）仍随 rename
                        // 提交；掉电后部分文件损坏的场景由重装自愈覆盖。
                        out.setExecutable(true, false)
                    }
                    zin.closeEntry()
                    entry = zin.nextEntry
                    count++
                    if (count % 2000 == 0) Log.i(TAG, "unpack progress $count entries")
                }
                Log.i(TAG, "unpacked $count entries in ${System.currentTimeMillis() - t0} ms")
            }
            // .installed 最后写（原子切换的提交点）
            File(staging, ".installed").writeText("installed at ${System.currentTimeMillis()}\n")

            val finalDir = File(filesDir, "engine-$sha16")
            if (!staging.renameTo(finalDir)) {
                Log.e(TAG, "rename staging->final FAILED")
                staging.deleteRecursively()
                return null
            }
            writeCurrent(filesDir, sha16)
            // t5：先登记新受保护基线再 GC，防止旧基线被永久锁死占盘
            File(filesDir, BASELINE_SHA16_FILE).writeText(sha16)
            repointSymlink(filesDir, finalDir)
            seedProfilePatch(filesDir, finalDir)
            refreshBundledAndroidPlugins(context, filesDir)
            gcKeep(filesDir, sha16)
            Log.i(TAG, "installed files/engine/$sha16")
        }
        Log.i(TAG, "install wall=${t} ms")
        return File(filesDir, "engine").canonicalFile
    }

    /** 当前 current 指针指向的 sha16（engine-current -> engine-<sha16>）；无则 null。 */
    fun currentSha16(filesDir: File): String? {
        val link = File(filesDir, ENGINE_CURRENT)
        if (!link.exists()) return null
        val target = runCatching { java.nio.file.Files.readSymbolicLink(link.toPath()) }.getOrNull()
        val name = target?.fileName?.toString().orEmpty()
        return name.removePrefix("engine-").takeIf { it.isNotEmpty() && it.length >= 16 }
    }

    /**
     * 解压升级包到 staging（升级链路专用；traversal 条目抛 [ZipPathTraversalException]）。
     * 与 [unpack] 相同的目录逃逸防护，目标由调用方指定（engine-staging/<sha16>）。
     */
    fun unpackZip(zipFile: File, staging: File) {
        if (staging.exists()) staging.deleteRecursively()
        staging.mkdirs()
        // 预检：解压循环前先扫一遍条目名。Android java.zip 对 "../" 条目在写出
        // 时抛的不是 ZipPathTraversalException（主机 JDK 才抛），错误码会落成
        // ERR_INSTALL；先扫条目名把两端口径统一为 ERR_PATH_TRAVERSAL，且一个
        // 文件都不写。
        ZipInputStream(FileInputStream(zipFile).buffered()).use { scan ->
            var entry = scan.nextEntry
            while (entry != null) {
                if (unsafeEntryName(entry.name)) {
                    staging.deleteRecursively()
                    throw ZipPathTraversalException("zip entry escapes staging: ${entry.name}")
                }
                entry = scan.nextEntry
            }
        }
        ZipInputStream(FileInputStream(zipFile).buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.isDirectory) {
                    File(staging, entry.name).mkdirs()
                } else {
                    val outFile = File(staging, entry.name)
                    val canonicalRoot = runCatching { staging.canonicalFile }.getOrNull()
                    val canonicalOut = runCatching { outFile.canonicalFile }.getOrNull()
                    if (canonicalRoot == null || canonicalOut == null ||
                        !canonicalOut.path.startsWith(canonicalRoot.path + File.separator)
                    ) {
                        staging.deleteRecursively()
                        throw ZipPathTraversalException("zip entry escapes staging: ${entry.name}")
                    }
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = zis.read(buf)
                            if (n < 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                    outFile.setExecutable(true, false)
                }
                entry = zis.nextEntry
            }
        }
    }

    /** 条目名安全预检（解压前）：含 ".." 段或绝对路径即不安全；空名同样拒绝。 */
    private fun unsafeEntryName(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || n.startsWith('/') || n.startsWith('\\')) return true
        if (n.length >= 3 && n[1] == ':' && (n[2] == '/' || n[2] == '\\')) return true
        return n.split('/', '\\').any { it == ".." }
    }

    /**
     * 安装提交（升级链路专用）：staging -> engine-<sha16>，并写 .installed。
     * 原子性：rename 成功才算提交；失败时 current 不动。
     * @return 新 sha16；失败返回 null
     */
    fun commitEngineTree(filesDir: File, staging: File, sha16: String): String? {
        val target = File(filesDir, "engine-$sha16")
        if (target.exists()) target.deleteRecursively()
        if (!staging.renameTo(target)) {
            Log.e(TAG, "commit FAILED: staging rename -> $sha16")
            return null
        }
        File(target, ".installed").writeText("$sha16 ${System.currentTimeMillis()}\n")
        Log.i(TAG, "engine tree committed: engine-$sha16")
        return sha16
    }

    /** 回滚：把 current 指针指回旧 sha16（旧目录仍在即恢复；指针统一走 [writeCurrent] 文本口径）。 */
    fun restoreCurrent(filesDir: File, sha16: String) {
        val target = File(filesDir, "engine-$sha16")
        if (target.exists()) writeCurrent(filesDir, sha16)
    }

    fun writeCurrent(filesDir: File, sha16: String) {
        val cur = File(filesDir, ENGINE_CURRENT)
        val tmp = File(filesDir, "$ENGINE_CURRENT.tmp")
        tmp.writeText(sha16)
        java.nio.channels.FileChannel.open(
            tmp.toPath(), java.nio.file.StandardOpenOption.WRITE,
        ).use { it.force(true) }
        // t5 实测：File.renameTo 在目标已存在时静默失败（Windows），升级链路
        // 覆盖旧指针会丢更新——改用 Files.move(REPLACE_EXISTING)，仍失败再删旧重命名。
        val moved = runCatching {
            java.nio.file.Files.move(tmp.toPath(), cur.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }.isSuccess
        if (!moved) {
            runCatching { cur.delete() }
            if (!tmp.renameTo(cur)) { tmp.delete() }
        }
    }

    private fun repointSymlink(filesDir: File, target: File) {
        val link = File(filesDir, "engine")
        try {
            // NOFOLLOW：悬空 symlink 时 File.exists() 跟随链接返回 false 而漏删
            // （t29 实测：旧目录被清后残留悬空链接，createSymbolicLink 报 FAILED）。
            val p = link.toPath()
            if (java.nio.file.Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                link.deleteRecursively()
            }
            java.nio.file.Files.deleteIfExists(p)
            java.nio.file.Files.createSymbolicLink(p, target.toPath())
        } catch (e: Exception) {
            Log.e(TAG, "symlink engine->${target.name} FAILED: ${e.message}")
        }
    }

    /**
     * t33：壳层必需的 profile patch 条目（android-device/android-shell/exec-host…）必须
     * 随载荷到达已装机设备（否则能力桥从未挂进 profile）。
     *
     * BUG-PERSIST-1 修正：DSH 0.4 下 cordis.patch.yml 同时是**用户设置文件**，旧实现
     * `copyTo(overwrite=true)` 每次启动清空用户的主题/深色模式/模型/插件开关。现改为
     * [ProfilePatchMerge] 无损合并：首装原样落盘；已存在则只追加模板中缺失且从未补过的
     * 顶层条目，用户条目一字不改，用户删掉的已补条目不回灌。
     */
    fun seedProfilePatch(filesDir: File, engineDir: File) {
        runCatching {
            val src = File(engineDir, "files/dsh-home/profiles/dsh-mobile/cordis.patch.yml")
            if (!src.isFile) {
                Log.i(TAG, "payload has no profile patch; nothing to seed")
                return
            }
            mergeProfilePatch(File(filesDir, "dsh-home"), src)
            // t33 实测：patch 挂上的条目按 '@dsh-android/plugin-device' 裸包名导入，
            // 解析锚在配置目录（DSH_HOME/profiles/dsh-mobile，resolveScope 找
            // package.json 后以 import.meta.resolve 解析）——该目录没有 node_modules
            // （桌面 profile 由 pnpm 落 node_modules，设备上没有）→ ModuleNotFoundError。
            // 补 node_modules 符号链接指回引擎树（不可变、按 sha16 版本化）。
            if (hasBundledProfileDependencies(engineDir)) {
                ensureProfileDependencies(filesDir, engineDir)
            } else {
                // Legacy payloads without the preinstalled profile still use the
                // engine store link. New payloads own a real profile node_modules.
                seedNodeModulesLink(filesDir, engineDir)
            }
        }.onFailure { Log.e(TAG, "seed profile patch FAILED: ${it.message}") }
    }

    /** BUG-PERSIST-1：模板 patch → 用户 patch 无损合并（见 [ProfilePatchMerge]）。 */
    fun mergeProfilePatch(home: File, template: File) {
        val dst = File(home, PROFILE_PATCH_REL)
        val manifest = File(home, ProfilePatchMerge.SEEDED_MANIFEST)
        val seeded = manifest.takeIf { it.isFile }?.readLines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
            ?: emptySet()
        val userText = dst.takeIf { it.isFile }?.readText()
        val result = ProfilePatchMerge.merge(userText, template.readText(), seeded)
        if (!result.ok) {
            Log.e(TAG, "profile patch: unrecognized structure; left untouched (user=${userText != null})")
            return
        }
        result.text?.let { text ->
            dst.parentFile?.mkdirs()
            val tmp = File(dst.parentFile, "${dst.name}.dsha-tmp")
            tmp.writeText(text)
            java.nio.file.Files.move(tmp.toPath(), dst.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        val nextSeeded = (seeded + result.templateKeys).sorted()
        if (nextSeeded.toSet() != seeded) manifest.writeText(nextSeeded.joinToString("\n", postfix = "\n"))
        Log.i(TAG, "profile patch merged: appended=${result.appended} user=${userText != null}")
    }

    private fun hasBundledProfileDependencies(engineDir: File): Boolean {
        val src = File(engineDir, "files/dsh-home/$PROFILE_REL")
        return File(src, "node_modules").isDirectory && File(src, "package.json").isFile
    }

    /**
     * t85: the bundled @dsh-android packages live in the profile's real
     * node_modules, which is seeded once and not replaced on reinstall. The
     * installed engine tree is immutable and may predate the APK, so refresh only
     * those bundled packages from the small APK asset on every start. Manifest
     * declarations and code shipped by a new APK then take effect on upgrade.
     * Market-installed plugins and user data are never touched.
     */
    private fun refreshBundledAndroidPlugins(context: Context, filesDir: File) {
        runCatching {
            val modules = File(File(filesDir, "dsh-home"), "$PROFILE_REL/node_modules")
            if (!modules.isDirectory) return
            val targetRoot = File(modules, "@dsh-android").apply { mkdirs() }
            val targetRootPath = targetRoot.canonicalPath + File.separator
            var copied = 0
            context.assets.open("engine/bundled-android-plugins.zip").use { input ->
                ZipInputStream(BufferedInputStream(input, 64 * 1024)).use { zin ->
                    var entry = zin.nextEntry
                    while (entry != null) {
                        val parts = entry.name.replace('\\', '/').split('/')
                        if (!entry.isDirectory && parts.size >= 2 && parts.none { it.isEmpty() || it == "." || it == ".." }) {
                            val pkgDir = File(targetRoot, parts[0])
                            val out = File(pkgDir, parts.drop(1).joinToString(File.separator))
                            if (out.canonicalPath.startsWith(targetRootPath)) {
                                val bytes = zin.readBytes()
                                if (!(out.isFile && out.readBytes().contentEquals(bytes))) {
                                    out.parentFile?.mkdirs()
                                    val tmp = File(out.parentFile, "${out.name}.t85.tmp")
                                    tmp.writeBytes(bytes)
                                    if (!tmp.renameTo(out)) {
                                        out.writeBytes(bytes)
                                        tmp.delete()
                                    }
                                    copied++
                                }
                            } else {
                                Log.w(TAG, "bundled plugin entry escapes target: ${entry.name}")
                            }
                        }
                        zin.closeEntry()
                        entry = zin.nextEntry
                    }
                }
            }
            Log.i(TAG, "bundled android plugins refreshed from APK: copied=$copied")
        }.onFailure { Log.e(TAG, "bundled android plugins refresh FAILED: ${it.message}") }
    }

    /**
     * t82: one-time seed for a device that already has DSH_HOME from an older APK.
     * Its node_modules was a symlink into the immutable engine tree. Replace only
     * that link with a real copied dependency directory, merge newly bundled
     * dependencies/bundles into the existing manifest without replacing user
     * entries, then record completion. A real directory already present (including
     * one left by an interrupted seed) is preserved.
     */
    private fun ensureProfileDependencies(filesDir: File, engineDir: File) {
        val home = File(filesDir, "dsh-home")
        if (!File(home, ".home-migrated").isFile) return
        if (File(home, PREINSTALL_MARKER).isFile) return
        val bundledProfile = File(engineDir, "files/dsh-home/$PROFILE_REL")
        val bundledModules = File(bundledProfile, "node_modules")
        val bundledManifest = File(bundledProfile, "package.json")
        if (!bundledModules.isDirectory || !bundledManifest.isFile) return

        val profile = File(home, PROFILE_REL).apply { mkdirs() }
        val modules = File(profile, "node_modules")
        val modulesPath = modules.toPath()
        if (java.nio.file.Files.isSymbolicLink(modulesPath)) {
            val oldTarget = runCatching { java.nio.file.Files.readSymbolicLink(modulesPath) }.getOrNull()
            java.nio.file.Files.delete(modulesPath)
            Log.i(TAG, "preinstall: removed legacy node_modules link -> $oldTarget")
        }
        if (!java.nio.file.Files.exists(modulesPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            val staging = File(profile, ".node_modules-preinstall.tmp")
            if (staging.exists()) staging.deleteRecursively()
            bundledModules.copyRecursively(staging, overwrite = true)
            if (!staging.renameTo(modules)) {
                staging.deleteRecursively()
                error("cannot publish preinstalled node_modules at ${modules.absolutePath}")
            }
            Log.i(TAG, "preinstall: copied bundled node_modules -> ${modules.absolutePath}")
        } else if (!java.nio.file.Files.isDirectory(modulesPath, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            error("profile node_modules is neither a directory nor a symlink: ${modules.absolutePath}")
        } else {
            Log.i(TAG, "preinstall: preserving existing real node_modules")
        }

        val manifest = File(profile, "package.json")
        if (!manifest.isFile) {
            bundledManifest.copyTo(manifest, overwrite = true)
        } else {
            mergeBundledDependencies(manifest, bundledManifest)
        }
        val marker = File(home, "$PREINSTALL_MARKER.tmp")
        marker.writeText("preinstalled at ${System.currentTimeMillis()}\n")
        java.nio.file.Files.move(
            marker.toPath(), File(home, PREINSTALL_MARKER).toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
        )
        Log.i(TAG, "preinstall: bundled defaults seeded into existing profile")
    }

    /** Preserve every existing dependency/bundle choice; only add missing bundled defaults. */
    private fun mergeBundledDependencies(target: File, bundled: File) {
        val current = JSONObject(target.readText(Charsets.UTF_8))
        val incoming = JSONObject(bundled.readText(Charsets.UTF_8))
        val deps = current.optJSONObject("dependencies") ?: JSONObject()
        val incomingDeps = incoming.optJSONObject("dependencies") ?: JSONObject()
        val added = mutableSetOf<String>()
        for (name in incomingDeps.keys()) {
            if (!deps.has(name)) {
                deps.put(name, incomingDeps.get(name))
                added.add(name)
            }
        }
        current.put("dependencies", deps)
        val dsh = current.optJSONObject("dsh") ?: JSONObject().also { current.put("dsh", it) }
        val profile = dsh.optJSONObject("profile") ?: JSONObject().also { dsh.put("profile", it) }
        val bundles = profile.optJSONArray("bundles") ?: JSONArray().also { profile.put("bundles", it) }
        val present = (0 until bundles.length()).mapNotNull { bundles.optString(it).takeIf { s -> s.isNotEmpty() } }.toSet()
        val incomingBundles = incoming.optJSONObject("dsh")?.optJSONObject("profile")?.optJSONArray("bundles")
        if (incomingBundles != null) {
            for (i in 0 until incomingBundles.length()) {
                val name = incomingBundles.optString(i)
                if (name in added && name !in present) bundles.put(name)
            }
        }
        val tmp = File(target.parentFile, "${target.name}.t82.tmp")
        tmp.writeText(current.toString(2) + "\n", Charsets.UTF_8)
        try {
            java.nio.file.Files.move(
                tmp.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun seedNodeModulesLink(filesDir: File, engineDir: File) {
        runCatching {
            val link = File(File(filesDir, "dsh-home"), "profiles/dsh-mobile/node_modules").toPath()
            val target = File(engineDir, "node_modules").toPath()
            if (java.nio.file.Files.isDirectory(link, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                Log.i(TAG, "real profile node_modules present; not replacing with engine link")
                return
            }
            if (java.nio.file.Files.isSymbolicLink(link)) {
                java.nio.file.Files.deleteIfExists(link)
            }
            java.nio.file.Files.createSymbolicLink(link, target)
            Log.i(TAG, "node_modules link seeded -> ${link}")
        }.onFailure { Log.e(TAG, "seed node_modules link FAILED: ${it.message}") }
    }

    /** t5：受保护基线 sha16（APK 内嵌载荷；首装时落盘标记）。 */
    fun baselineSha16(filesDir: File): String? =
        File(filesDir, BASELINE_SHA16_FILE).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.length >= 16 }

    /** current 可读则用 current；读失败回落受保护基线（升级链路取旧版用）。 */
    fun currentOrBaselineSha16(filesDir: File): String? = readCurrent(filesDir) ?: baselineSha16(filesDir)

    /** 基线树存在（engine-<baseline> 且 .installed 完整）才返回，否则 null。 */
    private fun baselineTree(filesDir: File, baselineSha16: String?): File? {
        if (baselineSha16 == null) return null
        val dir = File(filesDir, "engine-$baselineSha16")
        return if (dir.isDirectory && File(dir, ".installed").isFile) dir else null
    }

    /**
     * GC：保留 current + 1 份 previous（最新非 current）+ 受保护基线，其余 engine-* 清掉。
     * previous 取最新非 current 的目录（rename 提交会刷新目录 mtime），多余旧树一律删除。
     * engine-update（下载缓存）与 engine-staging（暂存）不是引擎树，不参与 GC。
     */
    fun gcKeep(filesDir: File, sha16: String) {
        val keep = sortedSetOf(sha16)
        baselineSha16(filesDir)?.let { keep.add(it) }
        val cur = readCurrent(filesDir) ?: return
        val engineDirs = filesDir.listFiles { f ->
            f.isDirectory && f.name.startsWith("engine-") &&
                !f.name.startsWith("engine-staging") && !f.name.startsWith("engine-update")
        } ?: return
        val previous = engineDirs
            .filter { it.name.removePrefix("engine-") != cur }
            .maxByOrNull { it.lastModified() }?.name?.removePrefix("engine-")
        previous?.let { keep.add(it) }
        engineDirs.forEach { d ->
            if (d.name.removePrefix("engine-") !in keep) {
                Log.i(TAG, "gc: removing ${d.name}")
                d.deleteRecursively()
            }
        }
        File(filesDir, "engine-staging").listFiles { f -> f.isDirectory }?.forEach { d ->
            if (d.name.removePrefix("engine-") != sha16) {
                Log.i(TAG, "gc: removing staging/${d.name}")
                d.deleteRecursively()
            }
        }
    }

    private fun readCurrent(filesDir: File): String? =
        File(filesDir, ENGINE_CURRENT).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }

    private fun sha256Of(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }

    private fun managesBundledProfile(homeTemplate: File): Boolean =
        File(homeTemplate, "$PROFILE_REL/node_modules").isDirectory && File(homeTemplate, "$PROFILE_REL/package.json").isFile

    private fun isRuntimeOwnedProfilePath(homeTemplate: File, rel: String): Boolean =
        managesBundledProfile(homeTemplate) &&
            (rel in HOME_SYNC_RUNTIME_OWNED_FILES || HOME_SYNC_RUNTIME_OWNED_PREFIXES.any { rel.startsWith(it) })

    /** 收集 payload 模板文件：relPath（'/' 分隔）-> "sha256:size"。哈希失败的文件跳过并记日志。 */
    private fun collectPayloadFiles(src: File): Map<String, String> {
        val out = linkedMapOf<String, String>()
        src.walkTopDown().forEach { f ->
            if (f.isFile) {
                val rel = src.toPath().relativize(f.toPath()).toString().replace('\\', '/')
                if (isRuntimeOwnedProfilePath(src, rel)) return@forEach
                val digest = runCatching { sha256Of(f) + ":" + f.length() }.getOrNull()
                if (digest != null) out[rel] = digest
                else Log.e(TAG, "hash payload file FAILED: $rel")
            }
        }
        return out
    }

    /** 清单原子写（tmp+fsync+rename）：审计记录 payload 当前内容，失败不写。 */
    private fun writeSyncManifest(home: File, payload: Map<String, String>) {
        runCatching {
            val tmp = File(home, "$HOME_SYNC_MANIFEST.tmp")
            tmp.printWriter().use { w ->
                for ((rel, digest) in payload) w.println("$rel\t$digest")
            }
            java.nio.channels.FileChannel.open(
                tmp.toPath(), java.nio.file.StandardOpenOption.WRITE,
            ).use { it.force(true) }
            if (!tmp.renameTo(File(home, HOME_SYNC_MANIFEST))) tmp.delete()
        }.onFailure { Log.e(TAG, "write sync manifest FAILED: ${it.message}") }
    }

    /**
     * t74：files/dsh-home 增量同步。homeDir 首启迁移后 home 层不再回灌——实测
     * （T69-CONNECT §10 遗留1）载荷更新后 home 层 cordis.patch.yml 需 adb push +
     * run-as cp 手推。逐文件比对目标 sha256/size 与 payload，不一致或缺失才覆盖；
     * 首启全量路径（homeDir 迁移 + 清单直接落）原样保留。失败回退：任何单文件拷贝
     * 异常记 Log.e 且不写清单，下次 boot 全量重试。payload 删减的文件不回删
     * （DSH_HOME 可能混用户数据，删除风险大于收益）。
     */
    fun syncHomeTemplate(filesDir: File, engineDir: File) {
        val home = File(filesDir, "dsh-home")
        val src = File(engineDir, "files/dsh-home")
        if (!src.isDirectory) {
            Log.i(TAG, "no home template in payload; nothing to sync")
            return
        }
        home.mkdirs()
        val payload = collectPayloadFiles(src)
        if (payload.isEmpty()) return
        var changed = 0
        var failed = false
        for ((rel, digest) in payload) {
            val base = rel.substringAfterLast('/')
            if (HOME_SYNC_SKIP_DIRS.any { rel == it || rel.startsWith("$it/") } ||
                base.startsWith('.') || base in HOME_SYNC_SKIP_BASENAMES || rel == PROFILE_PATCH_REL ||
                isRuntimeOwnedProfilePath(src, rel)
            ) continue
            val dst = File(home, rel)
            // 比对以目标哈希为准（清单仅作审计记录）：内容一致即零拷贝，
            // 外部漂移（adb push/手改）也能自愈。模板目录文件少，逐 boot 哈希开销可忽略。
            val same = dst.isFile && runCatching {
                sha256Of(dst) + ":" + dst.length()
            }.getOrNull() == digest
            if (same) continue
            runCatching {
                dst.parentFile?.mkdirs()
                File(src, rel).copyTo(dst, overwrite = true)
            }.onFailure {
                failed = true
                Log.e(TAG, "sync copy FAILED: $rel -> ${it.message}")
            }
            if (!failed) changed++
        }
        if (failed) {
            Log.e(TAG, "home sync incomplete; manifest not written, retry next boot")
            return
        }
        // 用户 patch 不整份回灌；只无损补齐壳层新增条目（老设备升级也吃到新 insert）。
        File(src, PROFILE_PATCH_REL).takeIf { it.isFile }?.let { tpl ->
            runCatching { mergeProfilePatch(home, tpl) }
                .onFailure { Log.e(TAG, "profile patch merge FAILED: ${it.message}") }
        }
        writeSyncManifest(home, payload)
        Log.i(TAG, "home sync: ${payload.size} files, changed=$changed")
    }
    /**
     * DSH_HOME = files/dsh-home（PRD FR-ENG-3）。profile 模板随引擎载荷分发
     * （files/dsh-home/，壳层附加件），首启一次性迁移到 app 私有目录并落标记，
     * 之后引擎写会话数据都在 DSH_HOME 内、引擎目录保持按 sha16 不可变。
     * 幂等：已迁移直接返回。
     */
    fun homeDir(filesDir: File): File {
        val home = File(filesDir, "dsh-home")
        // symlink 悬空时 canonicalFile 会抛——回落字面路径，sync 侧自行记日志
        val engineDir = runCatching { File(filesDir, "engine").canonicalFile }
            .getOrElse { File(filesDir, "engine") }
        if (File(home, ".home-migrated").isFile) {
            // t74：已迁移后 home 层不再回灌的缺口——每次 boot 按清单增量同步
            // （载荷未变时清单全命中，零拷贝）。APK 载荷更新走 install() 全量重装，
            // 随后 homeDir() 用新 engineDir 再同步一次。
            syncHomeTemplate(filesDir, engineDir)
            return home
        }
        val src = File(engineDir, "files/dsh-home")
        if (src.isDirectory) {
            home.mkdirs()
            src.copyRecursively(home, overwrite = true)
            File(home, ".home-migrated").writeText("migrated at ${System.currentTimeMillis()}\n")
            java.nio.channels.FileChannel.open(
                File(home, ".home-migrated").toPath(), java.nio.file.StandardOpenOption.WRITE,
            ).use { it.force(true) }
            if (File(src, "$PROFILE_REL/node_modules").isDirectory && File(src, "$PROFILE_REL/package.json").isFile) {
                File(home, PREINSTALL_MARKER).writeText("preinstalled from payload at ${System.currentTimeMillis()}\n")
            }
            // 首启全量路径：迁移即清单（免二次拷贝）
            writeSyncManifest(home, collectPayloadFiles(src))
            Log.i(TAG, "DSH_HOME migrated -> ${home.absolutePath}")
        } else {
            home.mkdirs()
        }
        return home
    }
}

/** 解压路径越界：zip 条目逃出目标目录（升级链路据此拒绝安装，PRD §7.3 路径越界）。 */
class ZipPathTraversalException(message: String) : RuntimeException(message)
