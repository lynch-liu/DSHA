package com.dsh.shell

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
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
 *   -> GC 保留 current + previous 两份
 *
 * 与 t103 原型（spike/tools/t103-install）同口径：rename 失败回滚 staging；
 * 安装进程被杀（ActivityManager 自动重启）由「current 缺失但 staging 残留」自愈。
 */
object EngineInstaller {
    private const val TAG = "EngineInstaller"
    const val ASSETS_ZIP = "engine/engine.zip"
    const val ENGINE_CURRENT = "engine-current"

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
    private val HOME_SYNC_RUNTIME_OWNED_FILES = setOf("$PROFILE_REL/package.json", "$PROFILE_REL/pnpm-lock.yaml")
    private val HOME_SYNC_RUNTIME_OWNED_PREFIXES = listOf("$PROFILE_REL/node_modules/")

    /** @return 已装载引擎目录 files/engine/<sha16>/（symlink 目标）；失败返回 null。 */
    fun ensure(context: Context): File? {
        val filesDir = context.filesDir
        // t29 修复：必须比对 APK 内 engine.zip 的 sha16 与 current——只信 current
        // 会让新 APK 的新载荷永远不装（实测：7880d236 载荷装了却仍跑旧树 59051552）。
        val assetSha16 = try {
            assetSha256(context).substring(0, 16)
        } catch (e: Exception) {
            Log.e(TAG, "read asset sha FAILED: ${e.message}")
            return null
        }
        val current = readCurrent(filesDir)
        if (current != null && current != assetSha16) {
            Log.i(TAG, "payload changed: current=$current asset=$assetSha16 -> reinstall")
            return install(context, filesDir, assetSha16)
        }
        if (current == null) return install(context, filesDir, assetSha16)
        val engineDir = File(filesDir, "engine-$current")
        if (engineDir.isDirectory && File(engineDir, ".installed").isFile) {
            repointSymlink(filesDir, engineDir)
            seedProfilePatch(filesDir, engineDir)
            return File(filesDir, "engine").canonicalFile
        }
        // current 指向的目录缺失/不完整：重装（幂等，staging 残留先清）
        Log.i(TAG, "current=$current incomplete -> reinstall")
        return install(context, filesDir, assetSha16)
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
            repointSymlink(filesDir, finalDir)
            seedProfilePatch(filesDir, finalDir)
            gcKeep(filesDir, sha16)
            Log.i(TAG, "installed files/engine/$sha16")
        }
        Log.i(TAG, "install wall=${t} ms")
        return File(filesDir, "engine").canonicalFile
    }

    private fun writeCurrent(filesDir: File, sha16: String) {
        val cur = File(filesDir, ENGINE_CURRENT)
        val tmp = File(filesDir, "$ENGINE_CURRENT.tmp")
        tmp.writeText(sha16)
        java.nio.channels.FileChannel.open(
            tmp.toPath(), java.nio.file.StandardOpenOption.WRITE,
        ).use { it.force(true) }
        if (!tmp.renameTo(cur)) { tmp.delete() }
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
     * t33：DSH_HOME 的 profile patch 层必须随载荷走。homeDir() 只在首启迁移一次
     * （.home-migrated 标记），之后载荷更新不会回灌——实测：payload 的
     * cordis.patch.yml 更新为 android-device insert 后设备 DSH_HOME 仍是旧 []，
     * 能力桥从未挂进 profile（"1 entry did not activate" 的真因之一）。
     * 每次安装后把小文件 patch 幂等重播种到 DSH_HOME（壳层拥有该层，用户数据
     * 不在此目录；profiles/dsh-mobile/cordis.yml 等仍由 homeDir 首启迁移管理）。
     */
    fun seedProfilePatch(filesDir: File, engineDir: File) {
        runCatching {
            val src = File(engineDir, "files/dsh-home/profiles/dsh-mobile/cordis.patch.yml")
            if (!src.isFile) {
                Log.i(TAG, "payload has no profile patch; nothing to seed")
                return
            }
            val dst = File(File(filesDir, "dsh-home"), "profiles/dsh-mobile/cordis.patch.yml")
            dst.parentFile?.mkdirs()
            src.copyTo(dst, overwrite = true)
            Log.i(TAG, "profile patch seeded -> ${dst.absolutePath}")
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

    private fun hasBundledProfileDependencies(engineDir: File): Boolean {
        val src = File(engineDir, "files/dsh-home/$PROFILE_REL")
        return File(src, "node_modules").isDirectory && File(src, "package.json").isFile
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

    /** GC：保留 current + previous 两份，其余 engine-* 清掉。 */
    private fun gcKeep(filesDir: File, sha16: String) {
        val keep = mutableSetOf(sha16)
        val cur = readCurrent(filesDir) ?: return
        val engineDirs = filesDir.listFiles { f -> f.name.startsWith("engine-") && !f.name.startsWith("engine-staging") && f.isDirectory }
        engineDirs?.forEach { d ->
            val name = d.name.removePrefix("engine-")
            if (name != cur) keep.add(name)
        }
        filesDir.listFiles { f -> f.isDirectory && f.name.startsWith("engine-") && f.name != "engine-$sha16" }
            ?.forEach { d ->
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
                base.startsWith('.') || base in HOME_SYNC_SKIP_BASENAMES || isRuntimeOwnedProfilePath(src, rel)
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
