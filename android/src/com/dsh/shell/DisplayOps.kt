package com.dsh.shell

import java.io.File

/**
 * FR-CAP-4 · M2b t5 · shell 通道 display 操作封装（纯命令构造 + dumpsys display 解析 + mute 台账）。
 *
 * 后台屏的操作面全部落在 shell 命令里（uid 2000 语义）：am start --display <id> 把活动
 * 放到指定屏（默认屏=用户屏，虚拟屏=M2b 后台屏）、dumpsys display 解析 display id、
 * appops muting 静音活动、am force-stop 释放。本对象只造命令与解析文本，不碰 Android
 * API —— JVM 自检（DisplayCheck）直接跑它。
 *
 * 移植自 DSH-Android core/platform/ShellUserService.kt 的命令面（Apache-2.0）：
 * "appops set --user <u> <pkg> PLAY_AUDIO <mode>"、MuteLedger（pkg<TAB>mode<TAB>user 台账）。
 */
internal object DisplayOps {
    /** 用户屏（内置屏）的 display id。 */
    const val DEFAULT_DISPLAY = 0

    /** mute 台账文件名（pkg<TAB>mode<TAB>user，进程重启后把声音还回去）。 */
    const val MUTE_LEDGER_NAME = "dsh_audio_mute"

    private val PKG = Regex("[A-Za-z0-9_.]+")

    /**
     * am start --display <id>：把 [component]（pkg/activity）或 [extraArgs] 里的活动
     * 启动到 [displayId]。空 component 时只带 --display（调用方自带完整 am 参数）。
     */
    fun launchCommand(displayId: Int, component: String? = null, extraArgs: String? = null): String {
        val c = if (component.isNullOrBlank()) "" else " -n " + component.trim()
        val x = if (extraArgs.isNullOrBlank()) "" else " " + extraArgs.trim()
        return "am start --display $displayId$c$x"
    }

    /** 释放命令：停掉在后台屏上启动过的 [pkg] 的全部活动（am force-stop）。 */
    fun stopCommand(pkg: String): String = "am force-stop " + pkg.trim()

    /** muting：把 [pkg] 的 PLAY_AUDIO 设为 ignore（用户 [user]，通常 0）。 */
    fun muteCommand(pkg: String, user: Int = 0): String =
        "appops set --user $user " + pkg.trim() + " PLAY_AUDIO ignore"

    /** 取消 muting：恢复到 [mode]（allow/default；台账里记的是原模式）。 */
    fun unmuteCommand(pkg: String, user: Int = 0, mode: String = "allow"): String =
        "appops set --user $user " + pkg.trim() + " PLAY_AUDIO " + mode.trim()

    /** muting 前读取 [pkg] 当前 PLAY_AUDIO 模式（记录原模式，恢复时按原样回灌）。 */
    fun getAudioModeCommand(pkg: String, user: Int = 0): String =
        "appops get --user $user " + pkg.trim() + " PLAY_AUDIO"

    /**
     * display id 解析：dumpsys display 的 mViewports 行
     * （DisplayViewport{... displayId=N, uniqueId='local:...' ...}）。
     * [uniqueIdContains] 命中即返回；无过滤时返回第一个 viewport（内置屏 = 0）。
     * 解析不到返回 null —— 调用方按降级处理，不猜。
     */
    fun parseDisplayId(dumpsysOutput: String?, uniqueIdContains: String? = null): Int? {
        if (dumpsysOutput.isNullOrEmpty()) return null
        val viewport = Regex("DisplayViewport\\{([^}]*)\\}").findAll(dumpsysOutput)
        for (v in viewport) {
            val body = v.groupValues[1]
            val id = Regex("displayId=(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (uniqueIdContains != null) {
                val unique = Regex("uniqueId='([^']*)'").find(body)?.groupValues?.get(1)
                if (unique == null || !unique.contains(uniqueIdContains, ignoreCase = true)) continue
            }
            return id
        }
        return null
    }

    /** dumpsys display 原始文本（经 shell 通道 exec 取得）。 */
    fun displayDumpCommand(): String = "dumpsys display"

    /** 台账文件：[dir] 下的 [MUTE_LEDGER_NAME]。 */
    fun ledgerFile(dir: File): File = File(dir, MUTE_LEDGER_NAME)
}

/**
 * mute 台账（移植自 DSH-Android ShellUserService.MuteLedger，Apache-2.0）：进程重启后
 * 把还静音着的 App 的声音还回去。行格式 "pkg<TAB>mode<TAB>user"。
 */
internal class MuteLedger(private val file: File) {
    private val entries = LinkedHashMap<String, Pair<String, Int>>()

    init {
        runCatching {
            file.takeIf { it.exists() }?.readLines()?.forEach { l ->
                val p = l.split('\t')
                if (p.size >= 2) entries[p[0]] = p[1] to (p.getOrNull(2)?.toIntOrNull() ?: 0)
            }
        }
    }

    fun contains(pkg: String) = pkg in entries
    fun get(pkg: String) = entries[pkg]
    fun put(pkg: String, mode: String, user: Int) { entries[pkg] = mode to user; save() }
    fun remove(pkg: String) { entries.remove(pkg); save() }

    /** 逐条恢复（set 成功即出账）；返回恢复条数。 */
    fun restoreAll(set: (String, String, Int) -> Boolean): Int = synchronized(this) {
        var n = 0
        for ((pkg, e) in entries.entries.toList()) {
            if (set(pkg, restoreMode(e.first), e.second)) { entries.remove(pkg); n++ }
        }
        save()
        n
    }

    fun size(): Int = entries.size

    /** 台账里的包名（恢复/展示用）。 */
    fun packages(): List<String> = entries.keys.toList()

    private fun save() {
        runCatching { file.parentFile?.mkdirs(); file.writeText(entries.entries.joinToString("") { "${it.key}\t${it.value.first}\t${it.value.second}\n" }) }
    }

    companion object {
        /** "PLAY_AUDIO: ignore; time=..." → "ignore"；未设置 → "default"。 */
        fun parseMode(output: String): String =
            Regex("PLAY_AUDIO: ([a-z_]+)").find(output)?.groupValues?.get(1) ?: "default"

        /** "default"（从未设置）写回 allow —— PLAY_AUDIO 的 default 就是 allow。 */
        fun restoreMode(mode: String) = if (mode == "default") "allow" else mode
    }
}
