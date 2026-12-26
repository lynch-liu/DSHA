package com.dsh.shell

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * T7 (tools-p1) real implementation of the files group: file_read / file_list / file_write.
 *
 * 本文件刻意零 Android 依赖（只用 java.io / java.security）：root 由 CapabilityTools 注入，
 * 因此 files 三条工具在没有 APK 的情况下也能在桌面 JVM 上跑回归
 * (spike/tools/t7-tools-p1/jvm-core-check)。桩实现给不出这种落盘证据，而 D-10 判据 ① 明确
 * 不接受「RPC 没报错 / 自报 ok=true」作为通过依据。
 *
 * 沙箱：所有路径都在 root 内解析，越界即 path_out_of_scope。root = getExternalFilesDir(null)，
 * 真机为 /storage/emulated/0/Android/data/com.dsh.shell/files —— 用户在「文件」App 可见，
 * adb shell 亦可直接读（d25353bb 实测），交叉验证因此成立。
 *
 * 参数口径 = CapabilityHub.kt 里声明的 inputSchema（工具清单权威 docs/T104-tools-14.md，
 * 机器可读清单 capability-manifest.json）。
 */
object CapabilityFileTools {
    /** 单次读取最多交给模型的文件字节数（超出只读头部并在结果里标注）。 */
    private const val MAX_READ_BYTES = 1_048_576L

    /** 返回给模型的文本块字符上限。 */
    private const val MAX_OUT_CHARS = 120_000

    /** file_write 单次写入上限。 */
    private const val MAX_WRITE_BYTES = 4L * 1024 * 1024

    private const val DEFAULT_LIST_LIMIT = 300
    private const val MAX_LIST_LIMIT = 2000
    private const val DEFAULT_READ_LINES = 2000
    private const val MAX_READ_LINES = 20_000

    private val TIME_FMT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    /** 路径解析结果：沙箱内的 File，或要上报的失败口径。 */
    sealed interface PathOutcome {
        class Ok(val file: File, val display: String) : PathOutcome
        class Bad(val code: String, val message: String) : PathOutcome
    }

    /** 统一工具结果；ok = false 时 code 进 ToolResult.error.code。
     *  lastDisplayError（FR-CAP-4）：后台屏（虚拟屏）不可用/创建失败的原因，PRD 6.2 要求
     *  把原因带回；非空时由 CapabilityHub.toolResult 平铺到 ToolResult 顶层字段。
     */
    data class Outcome(
        val ok: Boolean,
        val text: String,
        val code: String? = null,
        val lastDisplayError: String? = null,
    ) {
        companion object {
            fun ok(text: String) = Outcome(true, text, null)
            fun err(code: String, message: String, lastDisplayError: String? = null) = Outcome(false, message, code, lastDisplayError)
            fun ok(text: String, lastDisplayError: String?) = Outcome(true, text, null, lastDisplayError)
        }
    }

    /** 把模型给的路径解析进沙箱；空或缺省 = 沙箱根。 */
    fun resolve(root: File, raw: String?): PathOutcome {
        val rootCanonical = try {
            root.canonicalPath
        } catch (e: Exception) {
            return PathOutcome.Bad("bad_root", "tool root unavailable: " + e.javaClass.simpleName + ": " + e.message)
        }
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return PathOutcome.Ok(File(rootCanonical), ".")
        if (trimmed.indexOf(0.toChar()) >= 0) return PathOutcome.Bad("bad_path", "path contains a NUL character")
        val candidate = if (trimmed.startsWith("/")) File(trimmed) else File(rootCanonical, trimmed)
        val canonical = try {
            candidate.canonicalPath
        } catch (e: Exception) {
            return PathOutcome.Bad("bad_path", "cannot resolve " + trimmed + ": " + e.message)
        }
        if (canonical != rootCanonical && !canonical.startsWith(rootCanonical + File.separator)) {
            return PathOutcome.Bad(
                "path_out_of_scope",
                "refusing to touch a path outside the tool sandbox (root=" + rootCanonical + ", resolved=" + canonical + ")",
            )
        }
        val display = if (canonical == rootCanonical) "." else canonical.substring(rootCanonical.length + 1)
        return PathOutcome.Ok(File(canonical), display)
    }

    /** 与 file_list 不同：file_read 的空 path 没有意义（根是目录），直接 bad_args。 */
    fun read(root: File, args: Map<String, Any?>): Outcome {
        val path = str(args, "path")
        if (path.isNullOrBlank()) return Outcome.err("bad_args", "file_read needs a non-empty string argument path")
        return when (val r = resolve(root, path)) {
        is PathOutcome.Bad -> Outcome.err(r.code, r.message)
            is PathOutcome.Ok -> readText(r, args)
        }
    }

    fun list(root: File, args: Map<String, Any?>): Outcome = when (val r = resolve(root, str(args, "path") ?: ".")) {
        is PathOutcome.Bad -> Outcome.err(r.code, r.message)
        is PathOutcome.Ok -> listDir(r, int(args, "limit", DEFAULT_LIST_LIMIT))
    }

    fun write(root: File, args: Map<String, Any?>, call: CallContext? = null): Outcome = when (val r = resolve(root, str(args, "path"))) {
        is PathOutcome.Bad -> Outcome.err(r.code, r.message)
        is PathOutcome.Ok -> writeFile(r, args, call)
    }

    // ---- 参数取值（CapabilityTools 已把 JSON-RPC 的 args 转成 Map） ----

    private fun str(args: Map<String, Any?>, key: String): String? = args[key] as? String

    private fun int(args: Map<String, Any?>, key: String, default: Int): Int = when (val v = args[key]) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull() ?: default
        else -> default
    }

    private fun bool(args: Map<String, Any?>, key: String, default: Boolean): Boolean = when (val v = args[key]) {
        is Boolean -> v
        is String -> v.equals("true", ignoreCase = true)
        is Number -> v.toInt() != 0
        else -> default
    }

    private fun truncate(text: String): String =
        if (text.length <= MAX_OUT_CHARS) text
        else text.substring(0, MAX_OUT_CHARS) +
            "\n... [output truncated at " + MAX_OUT_CHARS + " chars]"

    private fun readText(target: PathOutcome.Ok, args: Map<String, Any?>): Outcome {
        val file = target.file
        if (!file.exists()) return Outcome.err("not_found", "no such file: " + target.display)
        if (file.isDirectory) return Outcome.err("is_directory", target.display + " is a directory; use file_list")
        if (!file.canRead()) return Outcome.err("unreadable", "cannot read " + target.display + " (permissions)")
        val size = file.length()
        val probe = ByteArray(8192)
        val probed = try {
            file.inputStream().use { input -> input.read(probe) }
        } catch (e: Exception) {
            return Outcome.err("read_failed", e.javaClass.simpleName + ": " + e.message)
        }
        if (probed > 0 && (0 until probed).any { probe[it] == 0.toByte() }) {
            return Outcome.err("binary_file", target.display + " looks binary (" + size + " bytes); file_read returns text only")
        }
        val bytes = try {
            if (size <= MAX_READ_BYTES) file.readBytes() else headOf(file, MAX_READ_BYTES.toInt())
        } catch (e: Exception) {
            return Outcome.err("read_failed", e.javaClass.simpleName + ": " + e.message)
        }
        val text = String(bytes, Charsets.UTF_8).replace("\r\n", "\n").replace("\r", "\n")
        val rows = text.split("\n")
        val totalLines = if (text.isEmpty()) 0 else rows.size
        val offset = int(args, "offset", 1).coerceAtLeast(1)
        val limit = int(args, "limit", DEFAULT_READ_LINES).coerceIn(1, MAX_READ_LINES)
        if (totalLines > 0 && offset > totalLines) {
            return Outcome.err("out_of_range", "offset=" + offset + " is past the last line (" + totalLines + " lines)")
        }
        val out = StringBuilder()
        out.append("file: ").append(target.display)
        out.append("  bytes=").append(size)
        out.append("  lines=").append(totalLines)
        if (size > MAX_READ_BYTES) out.append("  (first ").append(MAX_READ_BYTES).append(" bytes only)")
        out.append("  offset=").append(offset).append("  limit=").append(limit).append("\n")
        var shown = 0
        var index = offset - 1
        while (index < rows.size) {
            if (shown >= limit) {
                out.append("... +").append(rows.size - index).append(" more lines (raise the limit argument)\n")
                break
            }
            val row = (index + 1).toString() + ": " + rows[index] + "\n"
            if (out.length + row.length > MAX_OUT_CHARS) {
                out.append("... [output truncated at ").append(MAX_OUT_CHARS)
                    .append(" chars; ").append(rows.size - index).append(" lines not shown]\n")
                break
            }
            out.append(row)
            shown += 1
            index += 1
        }
        return Outcome.ok(truncate(out.toString().trimEnd()))
    }

    private fun headOf(file: File, wanted: Int): ByteArray {
        val buffer = ByteArray(wanted)
        var done = 0
        file.inputStream().use { input ->
            while (done < buffer.size) {
                val n = input.read(buffer, done, buffer.size - done)
                if (n <= 0) break
                done += n
            }
        }
        return if (done == buffer.size) buffer else buffer.copyOf(done)
    }

    private fun listDir(target: PathOutcome.Ok, limitIn: Int): Outcome {
        val dir = target.file
        if (!dir.exists()) return Outcome.err("not_found", "no such directory: " + target.display)
        if (!dir.isDirectory) return Outcome.err("not_a_directory", target.display + " is a file; use file_read")
        val entries = dir.listFiles() ?: return Outcome.err("unreadable", "cannot list " + target.display + " (permissions)")
        val limit = limitIn.coerceIn(1, MAX_LIST_LIMIT)
        val sorted = entries.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase(Locale.US) })
        val out = StringBuilder()
        out.append("dir: ").append(target.display)
            .append("  entries=").append(entries.size)
            .append("  showing=").append(minOf(limit, sorted.size)).append("\n")
        var shown = 0
        for (entry in sorted) {
            if (shown >= limit) {
                out.append("... +").append(sorted.size - limit).append(" more entries (raise the limit argument)\n")
                break
            }
            val isDir = entry.isDirectory
            val size = if (isDir) 0L else entry.length()
            out.append(if (isDir) "D  " else "F  ")
                .append(padLeft(size, 12)).append("  ")
                .append(TIME_FMT.format(Date(entry.lastModified()))).append("  ")
                .append(if (isDir) entry.name + "/" else entry.name).append("\n")
            shown += 1
        }
        if (shown == 0) out.append("(empty directory)")
        return Outcome.ok(truncate(out.toString().trimEnd()))
    }

    private fun padLeft(value: Long, width: Int): String {
        val text = value.toString()
        return if (text.length >= width) text else " ".repeat(width - text.length) + text
    }

    /** 写 UTF-8 文本；默认建父目录；写完回读校验并给 sha256（交叉验证的机器可核对锚点）。 */
    private fun writeFile(target: PathOutcome.Ok, args: Map<String, Any?>, call: CallContext?): Outcome {
        val path = str(args, "path")
        if (path.isNullOrBlank()) return Outcome.err("bad_args", "file_write needs a non-empty string argument path")
        val content = str(args, "content") ?: return Outcome.err("bad_args", "file_write needs a string argument content")
        val append = bool(args, "append", false)
        val mkdir = bool(args, "mkdir", true)
        val file = target.file
        if (file.isDirectory) return Outcome.err("is_directory", target.display + " is a directory")
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_WRITE_BYTES) {
            return Outcome.err("too_large", "content is " + bytes.size + " bytes; the cap is " + MAX_WRITE_BYTES)
        }
        val parent = file.parentFile
        if (parent != null && !parent.exists()) {
            if (!mkdir) return Outcome.err("no_parent", "parent directory missing: " + parent.name + " (pass mkdir=true)")
            if (!parent.mkdirs() && !parent.isDirectory) return Outcome.err("mkdir_failed", "cannot create " + parent.absolutePath)
        }
        // A write is a real side effect: re-check the call is still live before touching disk.
        call?.ensureActive()
        try {
            FileOutputStream(file, append).use { stream -> stream.write(bytes); stream.flush() }
        } catch (e: Exception) {
            return Outcome.err("write_failed", e.javaClass.simpleName + ": " + e.message)
        }
        val onDisk = file.length()
        val digest = try {
            MessageDigest.getInstance("SHA-256").digest(file.readBytes()).toHex().substring(0, 16)
        } catch (e: Exception) {
            return Outcome.err("verify_failed", "wrote " + target.display + " but cannot read it back: " + e.message)
        }
        val sizeOk = if (append) onDisk >= bytes.size && onDisk > 0 else onDisk == bytes.size.toLong()
        val report = "wrote " + bytes.size + " bytes to " + target.display + " (append=" + append + ")\n" +
            "absolute: " + file.absolutePath + "\n" +
            "size_on_disk=" + onDisk + "  sha256=" + digest + "  readback=" + (if (sizeOk) "match" else "MISMATCH")
        return if (sizeOk) Outcome.ok(report) else Outcome.err("verify_failed", report)
    }

    private fun ByteArray.toHex(): String {
        val builder = StringBuilder(size * 2)
        for (b in this) {
            val v = b.toInt() and 0xFF
            builder.append("0123456789abcdef".substring(v ushr 4, (v ushr 4) + 1))
                .append("0123456789abcdef".substring(v and 0x0F, (v and 0x0F) + 1))
        }
        return builder.toString()
    }
}
