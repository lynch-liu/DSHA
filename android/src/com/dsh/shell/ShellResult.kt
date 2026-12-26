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
