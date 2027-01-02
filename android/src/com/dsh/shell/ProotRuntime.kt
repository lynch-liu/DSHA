package com.dsh.shell

import android.content.Context
import android.util.Log
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * M4.3 proot 运行时集成：proot 动态形态二进制 + 最小 rootfs 的首次解压与路径解析。
 *
 * PROVENANCE（沿用 M4.2 spike 口径，repo/spike/proot/build/notes/REPORT.md）：
 *   - proot: termux/proot v5.1.107.99（spike build，FORCE_INTERP argv-patch）
 *     源: repo/spike/proot/build/src/proot-spike/  NDK r30 clang
 *     --target=aarch64-linux-android26  sha256=897ab31c6e0339c44a7126315745a067b15c31fd34a7bf6b96b076b2f82cd2e8
 *     299048 bytes, DT_NEEDED=libc.so+libtalloc.so（动态形态；静态 9.4MB 不打包）
 *   - talloc: talloc 2.3.1  libtalloc.so  sha256=731d7dfea891ea02c48bb3fe837e95990f0038af59c0e3aacc96bcda9c35feef
 *     44664 bytes
 *   - rootfs: minimal bionic-native arm64 rootfs
 *     bin/{dash,sh,apt-stub,argvprinter,hello}  etc/{passwd,group,resolv.conf}
 *     源: repo/spike/proot/build/rootfs-src/
 *
 * 落点：
 *   proot 二进制 + libtalloc.so → files/dsh-home/bin/（DSH_HOME/bin，与既有透明层同域）
 *   rootfs → files/dsh-home/rootfs/（默认 rootfs_dir，与 spec DRIVER-KEYS 口径一致）
 *
 * 红线：proot 静态形态（9.4MB）不打包；临时文件工作区内；不自行 build/装机/git（R10）。
 */
object ProotRuntime {
    private const val TAG = "ProotRuntime"

    const val ROOTFS_DIR_NAME = "rootfs"
    const val ROOTFS_MARKER = ".rootfs-extracted"
    const val ROOTFS_ASSET = "engine/proot/rootfs.zip"
    const val PROOT_BIN_ASSET = "engine/proot/proot_dynamic"
    const val TALLOC_ASSET = "engine/proot/libtalloc.so"
    const val PROOT_BIN_NAME = "proot_dynamic"
    const val TALLOC_LIB_NAME = "libtalloc.so"

    /** proot 二进制目录（DSH_HOME/bin，proot_dynamic 与 libtalloc.so 同处）。 */
    fun prootBinDir(filesDir: File): File = File(File(filesDir, "dsh-home"), "bin")

    /** rootfs 目录（默认 files/dsh-home/rootfs）。 */
    fun rootfsDir(filesDir: File): File = File(File(filesDir, "dsh-home"), ROOTFS_DIR_NAME)

    /** proot 二进制绝对路径。 */
    fun prootBinPath(filesDir: File): String = File(prootBinDir(filesDir), PROOT_BIN_NAME).absolutePath

    /**
     * 首次解压 rootfs（幂等）：marker 文件存在即跳过（二次运行为校验在位 no-op）。
     * APK assets/engine/proot/rootfs.zip → files/dsh-home/rootfs/
     * @return true=本次实际解压（first_run），false=已在位（no-op）
     */
    fun ensureRootfs(context: Context, filesDir: File): Boolean {
        val root = rootfsDir(filesDir)
        val marker = File(root, ROOTFS_MARKER)
        if (marker.isFile) return false
        return runCatching {
            root.mkdirs()
            var count = 0
            ZipInputStream(BufferedInputStream(context.assets.open(ROOTFS_ASSET), 64 * 1024)).use { zin ->
                var entry = zin.nextEntry
                while (entry != null) {
                    val parts = entry.name.replace('\\', '/').split('/')
                    if (parts.any { it.isEmpty() || it == "." || it == ".." }) {
                        throw SecurityException("rootfs zip entry escapes target: ${entry.name}")
                    }
                    val out = File(root, parts.joinToString("/"))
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
                        out.setExecutable(true, false)
                    }
                    zin.closeEntry()
                    entry = zin.nextEntry
                    count++
                }
            }
            marker.writeText("rootfs extracted at ${System.currentTimeMillis()}\n")
            Log.i(TAG, "rootfs extracted: $count entries -> ${root.absolutePath}")
            true
        }.onFailure {
            Log.e(TAG, "rootfs extraction FAILED: ${it.message}")
            root.deleteRecursively()
        }.getOrDefault(false)
    }

    /**
     * 提取/自愈 proot 二进制 + libtalloc.so（幂等）：内容一致则零拷贝跳过，
     * 覆盖升级遇到旧版损坏二进制（如 297800 B 坏件）时原子替换为 APK 内好件。
     * APK assets/engine/proot/proot_dynamic + assets/engine/proot/libtalloc.so → files/dsh-home/bin/
     */
    fun ensureProotBinaries(context: Context, filesDir: File) {
        val binDir = prootBinDir(filesDir)
        binDir.mkdirs()
        for ((asset, name) in listOf(PROOT_BIN_ASSET to PROOT_BIN_NAME, TALLOC_ASSET to TALLOC_LIB_NAME)) {
            val target = File(binDir, name)
            runCatching {
                val assetBytes = context.assets.open(asset).use { it.readBytes() }
                if (!needsBinaryUpdate(target, assetBytes)) return@runCatching
                val tmp = File(binDir, "$name.tmp")
                FileOutputStream(tmp).use { it.write(assetBytes) }
                tmp.setExecutable(true, false)
                val replaced = runCatching {
                    java.nio.file.Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    )
                }.isSuccess
                if (!replaced) {
                    target.delete()
                    if (!tmp.renameTo(target)) tmp.delete()
                }
                target.setExecutable(true, false)
                Log.i(TAG, "proot binary synced: $name (${assetBytes.size} B) -> ${target.absolutePath}")
            }.onFailure { Log.e(TAG, "proot binary extraction FAILED: $name: ${it.message}") }
        }
    }

    /** 纯函数判定（主机单测复用）：缺失、长度不同或字节不一致时返回 true。 */
    fun needsBinaryUpdate(target: File, expectedBytes: ByteArray): Boolean {
        if (!target.isFile || target.length() != expectedBytes.size.toLong()) return true
        return !target.readBytes().contentEquals(expectedBytes)
    }

    /** 一次性确保 proot 运行时就绪（rootfs + 二进制）。EngineService 启动时调用。 */
    fun ensure(context: Context, filesDir: File) {
        ensureProotBinaries(context, filesDir)
        ensureRootfs(context, filesDir)
    }
}
