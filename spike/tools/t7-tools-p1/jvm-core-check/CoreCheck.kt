package com.dsh.shell

import java.io.File
import java.security.MessageDigest

/**
 * t7 tools-p1 · files 三条工具的桌面 JVM 回归（不需要设备、不需要 APK）。
 *
 * 为什么要它：D-10 判据 ① 不接受「RPC 没报错 / 自报 ok=true」当证据。桩实现时代，唯一能证伪
 * 「假通过」的就是把 CapabilityFileTools 真跑一遍并核对落盘字节。本 harness 直接吃壳侧同一份
 * Kotlin 源（repo/android/src/com/dsh/shell/CapabilityFileTools.kt），跑的是 APK 里 will 跑的
 * 同一套逻辑；sha256 用 java.security 独立算一遍再和工具自报值对撞。
 *
 * 用法（见同目录 run-core-check.ps1）：
 *   kotlinc -d out CapabilityFileTools.kt CoreCheck.kt
 *   java -cp kotlin-stdlib.jar;out com.dsh.shell.CoreCheckKt <scratchRoot>
 */
private var passed = 0
private var failed = 0
private val failures = mutableListOf<String>()

private fun check(name: String, condition: Boolean, detail: String = "") {
    if (condition) {
        passed += 1
        println("PASS  " + name)
    } else {
        failed += 1
        failures.add(name)
        println("FAIL  " + name + (if (detail.isEmpty()) "" else "  :: " + detail))
    }
}

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
    val sb = StringBuilder()
    for (b in digest) sb.append("0123456789abcdef".substring((b.toInt() shr 4) and 0x0F, ((b.toInt() shr 4) and 0x0F) + 1))
        .append("0123456789abcdef".substring(b.toInt() and 0x0F, (b.toInt() and 0x0F) + 1))
    return sb.toString()
}

private fun args(vararg pairs: Pair<String, Any?>): Map<String, Any?> = mapOf(*pairs)

fun main(rawArgs: Array<String>) {
    val requested = rawArgs.getOrNull(0)
    val root = if (requested == null) {
        File(File(System.getProperty("java.io.tmpdir"), "t7-core-check"), "sandbox")
    } else {
        File(requested)
    }
    if (root.exists()) root.deleteRecursively()
    root.mkdirs()
    println("t7 files-tool core check")
    println("sandbox root = " + root.absolutePath)

    // 1. file_write -> 落盘 + 自报 sha256 与独立算法一致
    // 不带尾随换行：带尾随 \n 时文件第 4 行是空行，工具如实显示，回读断言按纯文本比较
    val text = "line one\nline two\nline three"
    val write = CapabilityFileTools.write(root, args("path" to "notes/todo.txt", "content" to text))
    check("write ok", write.ok, write.text)
    val onDisk = File(root, "notes/todo.txt")
    check("write landed on disk", onDisk.isFile && onDisk.length() == text.toByteArray().size.toLong(), onDisk.absolutePath)
    val independent = sha256(onDisk)
    check("reported sha256 matches independent sha256", write.text.contains("sha256=" + independent.substring(0, 16)),
        "expected prefix " + independent.substring(0, 16) + " in: " + write.text)
    check("readback marker", write.text.contains("readback=match"), write.text)
    check("absolute path shown", write.text.contains(onDisk.absolutePath.replace("\\", "/")) || write.text.contains(onDisk.absolutePath), write.text)

    // 2. file_read 回读一致（判据：file_write 能被 file_read 回读一致）
    val read = CapabilityFileTools.read(root, args("path" to "notes/todo.txt"))
    check("read ok", read.ok, read.text)
    check("read shows all 3 content lines", read.text.contains("1: line one") && read.text.contains("2: line two") && read.text.contains("3: line three"), read.text)
    check("read reports byte count", read.text.contains("bytes=" + text.toByteArray().size), read.text)
    // 回读比较：剥掉 "N: " 行号前缀后应与写入文本一致
    val recovered = read.text.lineSequence().drop(1).map { it.substringAfter(": ") }.toList()
        .let { rows -> if (rows.lastOrNull().isNullOrEmpty()) rows.dropLast(1) else rows }
        .joinToString("\n").trimEnd()
    check("read round-trip equals written text", recovered == text.trimEnd(), "got: " + recovered)

    // 3. 分页：offset/limit 行号连续且不错位
    val many = (1..50).joinToString("\n") { "row-" + it } + "\n"
    CapabilityFileTools.write(root, args("path" to "many.txt", "content" to many))
    val page = CapabilityFileTools.read(root, args("path" to "many.txt", "offset" to 41, "limit" to 5))
    check("paged read ok", page.ok, page.text)
    check("paged read starts at offset", page.text.contains("41: row-41"), page.text)
    check("paged read honours limit", page.text.contains("45: row-45") && !page.text.contains("46: row-46"), page.text)
    check("paged read says more lines remain", page.text.contains("more lines"), page.text)
    val badPage = CapabilityFileTools.read(root, args("path" to "many.txt", "offset" to 999))
    check("offset past EOF is out_of_range", !badPage.ok && badPage.code == "out_of_range", badPage.text)

    // 4. 追加写
    val appended = CapabilityFileTools.write(root, args("path" to "notes/todo.txt", "content" to "appended\n", "append" to true))
    check("append ok", appended.ok, appended.text)
    check("append grew the file", appended.text.contains("size_on_disk=" + (onDisk.length())), appended.text)
    check("append kept the head", CapabilityFileTools.read(root, args("path" to "notes/todo.txt")).text.contains("1: line one"))

    // 5. 不建父目录时失败口径
    val noParent = CapabilityFileTools.write(root, args("path" to "deep/nest/x.txt", "content" to "x", "mkdir" to false))
    check("mkdir=false missing parent -> no_parent", !noParent.ok && noParent.code == "no_parent", noParent.text)
    val withMkdir = CapabilityFileTools.write(root, args("path" to "deep/nest/x.txt", "content" to "x"))
    check("default mkdir creates parent", withMkdir.ok, withMkdir.text)

    // 6. file_list：目录在前、按名排序、类型/大小/时间三列
    val listing = CapabilityFileTools.list(root, args("path" to "notes"))
    check("list ok", listing.ok, listing.text)
    val rootListing = CapabilityFileTools.list(root, args())
    check("list root shows dirs with trailing slash", rootListing.text.contains("notes/") && rootListing.text.contains("deep/"), rootListing.text)
    check("list root shows files", rootListing.text.contains("many.txt"), rootListing.text)
    check("list marks entry count", rootListing.text.contains("entries="), rootListing.text)
    val nested = CapabilityFileTools.list(root, args("path" to "deep"))
    check("list subdir", nested.ok && nested.text.contains("nest/"), nested.text)
    val empty = File(root, "empty"); empty.mkdirs()
    val emptyList = CapabilityFileTools.list(root, args("path" to "empty"))
    check("empty directory marker", emptyList.ok && emptyList.text.contains("(empty directory)"), emptyList.text)
    val listLimit = CapabilityFileTools.list(root, args("path" to ".", "limit" to 1))
    check("list limit truncates with notice", listLimit.text.contains("more entries"), listLimit.text)
    val listFile = CapabilityFileTools.list(root, args("path" to "many.txt"))
    check("list on a file -> not_a_directory", !listFile.ok && listFile.code == "not_a_directory", listFile.text)

    // 7. 失败口径
    val missing = CapabilityFileTools.read(root, args("path" to "nope.txt"))
    check("missing file -> not_found", !missing.ok && missing.code == "not_found", missing.text)
    val readDir = CapabilityFileTools.read(root, args("path" to "notes"))
    check("read a directory -> is_directory", !readDir.ok && readDir.code == "is_directory", readDir.text)
    val noArgs = CapabilityFileTools.write(root, args("path" to "x.txt"))
    check("write without content -> bad_args", !noArgs.ok && noArgs.code == "bad_args", noArgs.text)
    val noPath = CapabilityFileTools.read(root, args())
    check("read without path -> bad_args", !noPath.ok && noPath.code == "bad_args", noPath.text)

    // 8. 二进制拒绝
    val binFile = File(root, "blob.bin")
    binFile.writeBytes(byteArrayOf(0x01, 0x02, 0x00, 0x03, 0xFF.toByte()))
    val binRead = CapabilityFileTools.read(root, args("path" to "blob.bin"))
    check("binary file -> binary_file", !binRead.ok && binRead.code == "binary_file", binRead.text)

    // 9. 沙箱越界（判据之外的硬口径：不得被提示词骗出 root）
    val escape1 = CapabilityFileTools.resolve(root, "../outside.txt")
    check("relative escape rejected", escape1 is CapabilityFileTools.PathOutcome.Bad &&
        (escape1 as CapabilityFileTools.PathOutcome.Bad).code == "path_out_of_scope", escape1.toString())
    val escape2 = CapabilityFileTools.resolve(root, "/etc/passwd")
    check("absolute escape rejected", escape2 is CapabilityFileTools.PathOutcome.Bad, escape2.toString())
    val escape3 = CapabilityFileTools.read(root, args("path" to "notes/../../outside.txt"))
    check("nested escape rejected", !escape3.ok && escape3.code == "path_out_of_scope", escape3.text)
    val inside = CapabilityFileTools.resolve(root, "./notes/../notes/todo.txt")
    check("dot segments inside sandbox accepted", inside is CapabilityFileTools.PathOutcome.Ok &&
        (inside as CapabilityFileTools.PathOutcome.Ok).display.replace("\\", "/").endsWith("notes/todo.txt"), inside.toString())
    val prefixTrap = File(root.parentFile, root.name + "-evil")
    prefixTrap.mkdirs()
    val trap = CapabilityFileTools.resolve(root, File(root.parentFile, root.name + "-evil/secret.txt").absolutePath)
    check("sibling prefix dir rejected", trap is CapabilityFileTools.PathOutcome.Bad, trap.toString())
    prefixTrap.deleteRecursively()

    // 10. 非 ASCII 往返（中文 + emoji）
    val unicode = "设备工具面 · 中文 \u0065\u006D\u006F\u006A \n第二行\n"
    val uw = CapabilityFileTools.write(root, args("path" to "u.txt", "content" to unicode))
    check("unicode write ok", uw.ok, uw.text)
    val ur = CapabilityFileTools.read(root, args("path" to "u.txt"))
    check("unicode round-trip keeps text", ur.text.contains("设备工具面") && ur.text.contains("第二行"), ur.text)
    check("unicode byte count is UTF-8", uw.text.contains("bytes to u.txt (append=false)") &&
        ur.text.contains("bytes=" + unicode.toByteArray().size), ur.text)

    // 11. CRLF 归一
    val crlf = File(root, "crlf.txt")
    crlf.writeText("a\r\nb\r\nc", Charsets.UTF_8)
    val cr = CapabilityFileTools.read(root, args("path" to "crlf.txt"))
    check("CRLF normalized", cr.ok && cr.text.contains("1: a") && cr.text.contains("3: c"), cr.text)

    // 12. 空文件
    File(root, "empty.txt").writeText("", Charsets.UTF_8)
    val er = CapabilityFileTools.read(root, args("path" to "empty.txt"))
    check("empty file reads with lines=0", er.ok && er.text.contains("lines=0"), er.text)

    // 13. 超 1 MiB 只读头部
    val big = StringBuilder()
    while (big.length < 1_200_000) big.append("0123456789abcdef\n")
    val bigWrite = CapabilityFileTools.write(root, args("path" to "big.txt", "content" to big.toString()))
    check("large write ok", bigWrite.ok, bigWrite.text.take(160))
    val bigRead = CapabilityFileTools.read(root, args("path" to "big.txt", "limit" to 3))
    check("large read caps at head and says so", bigRead.ok && bigRead.text.contains("first 1048576 bytes only"), bigRead.text.take(200))
    check("large read still numbered from line 1", bigRead.text.contains("1: 0123456789abcdef"), bigRead.text.take(200))
    File(root, "big.txt").delete()

    println("")
    println("core-check summary: passed=" + passed + " failed=" + failed)
    if (failed > 0) println("failed cases: " + failures.joinToString(", "))
    println("CORE_CHECK " + (if (failed == 0) "PASS" else "FAIL"))
    if (failed > 0) kotlin.system.exitProcess(1)
}
