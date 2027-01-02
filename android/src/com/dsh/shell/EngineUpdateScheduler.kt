package com.dsh.shell

import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * M3 引擎升级 · 检查节奏（PRD §7.5 硬规则 3 的安卓口径；2026-12-28 用户拍板改版）。
 *
 * - **开启即检查**：引擎每次启动时自动检查一次更新，**不周期轮询**
 *   （原「每日一次 + ±20% 抖动」随轮询取消而移除）；
 * - 自动检查只静默查清单（engine-latest.json），绝不下载；
 * - 检查失败：记 failStreak，在「引擎」页给可读原因，手动「检查更新」可重试；
 * - 下载/安装失败的重试退避保留：retryBase=1h × 2^streak，封顶（抖动已移除）。
 *
 * 状态落盘 engine-update-scheduler.json（enabled/lastCheckAt/failStreak）。
 */
object EngineUpdateScheduler {
    private const val TAG = "EngineUpdateScheduler"
    private const val STATE_FILE = "engine-update-scheduler.json"

    const val RETRY_BASE_MS = 60 * 60 * 1000L        // 失败后首次重试 1h
    const val MAX_BACKOFF_MS = 24 * 60 * 60 * 1000L // 退避上限

    data class State(
        val enabled: Boolean = true,
        val lastCheckAt: Long? = null,
        val failStreak: Int = 0,
    ) {
        companion object {
            fun fromJson(o: JSONObject): State = State(
                enabled = o.optBoolean("enabled", true),
                lastCheckAt = o.optLong("lastCheckAt", 0L).takeIf { it > 0 },
                failStreak = o.optInt("failStreak", 0),
            )
        }
    }

    fun load(filesDir: File): State = runCatching {
        val f = File(filesDir, STATE_FILE)
        if (!f.isFile) return State()
        State.fromJson(JSONObject(f.readText()))
    }.getOrDefault(State())

    fun save(filesDir: File, state: State) {
        runCatching {
            val o = JSONObject()
            o.put("enabled", state.enabled)
            o.put("lastCheckAt", state.lastCheckAt ?: 0)
            o.put("failStreak", state.failStreak)
            File(filesDir, "$STATE_FILE.tmp").writeText(o.toString())
            File(filesDir, STATE_FILE).writeText(o.toString()) // tmp+rename 原子口径见 EngineInstaller
        }.onFailure { Log.e(TAG, "scheduler state save FAILED: ${it.message}") }
    }

    /** 失败后的重试延迟：1h × 2^streak，封顶（抖动已随轮询取消而移除）。 */
    fun retryDelay(streak: Int): Long =
        (RETRY_BASE_MS * (1L shl streak.coerceAtMost(10))).coerceAtMost(MAX_BACKOFF_MS)

    /** 每次开启引擎时记一次检查（同一启动会话内由调用方保证只调一次）。 */
    fun checkOnStart(state: State, now: Long = System.currentTimeMillis()): State =
        state.copy(lastCheckAt = now)

    fun recordFailure(state: State, now: Long = System.currentTimeMillis()): State =
        state.copy(lastCheckAt = now, failStreak = state.failStreak + 1)

    fun recordSuccess(state: State, now: Long = System.currentTimeMillis()): State =
        state.copy(lastCheckAt = now, failStreak = 0)
}
