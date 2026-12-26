package com.dsh.shell

/**
 * FR-SHK-4 (PRD 6.6): 一条 shell-user 命令的结果；[via] 记录执行通道（"Shizuku" / "ADB"），
 * 由 DeviceShell 统一入口打标（Shizuku 优先，否则自连 ADB）。
 */
data class ShellResult(val code: Int, val output: String, val via: String = "Shizuku")

/**
 * 需要 shell-user 通道而 Shizuku 未就绪时抛出。能力层把它转成 Shizuku 卡片（FR-SHK-5，
 * 与 FR-CAP-2 permission_missing 同一机制），就绪后自动重试原调用。
 */
class ShellUnavailableException(val state: ShellAccess.ShellState) : Exception("Shizuku is not ready: " + state.reason)

/** FR-SHK-5 卡片 what 值：composer/卡片槽按它渲染 Shizuku 卡。 */
const val SHIZUKU_WHAT = "Shizuku"
const val VIA_SHIZUKU = "Shizuku"

/** exec 输出上限（两通道一致；binder 事务远小于此，兜底防失控输出）。 */
const val EXEC_OUTPUT_CAP = 64_000

/**
 * exec 结果解析加固（"exitCode<NL>output" 线上格式，两通道共用）。
 * - raw 为空 → code -1、output 空（绝不把空响应当成功）；
 * - 首行数字 → 该码，其余原文为 output（截断到 [EXEC_OUTPUT_CAP]）；
 * - 首行非数字/无换行的垃圾 → code -1、整段 raw 进 output（调用方看得见坏在哪）；
 * - 无换行且整段是数字 → code=该数、output 空。
 */
fun parseExecResult(raw: String?, via: String = VIA_SHIZUKU): ShellResult {
    val text = raw ?: ""
    val nl = text.indexOf('\n')
    return when {
        text.isEmpty() -> ShellResult(-1, "", via)
        nl < 0 -> {
            val only = text.trim()
            val code = only.toIntOrNull() ?: -1
            ShellResult(code, if (code.toString() == only) "" else only, via)
        }
        else -> {
            val head = text.substring(0, nl).trim()
            val code = head.toIntOrNull() ?: -1
            val out = text.substring(nl + 1).take(EXEC_OUTPUT_CAP)
            ShellResult(code, out, via)
        }
    }
}
