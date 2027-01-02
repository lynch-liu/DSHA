package com.dsh.shell.trigger

/**
 * M4 FR-AUTO：规则门禁环（移植上游 `core/trigger/RuleGate.kt`，纯 Kotlin 可 JVM 单测）。
 *
 * 语义（上游同口径）：
 * - 冷却期内到达的事件 → Dropped（规则静默，不可见原因落 rule_runs）；
 * - 规则正在执行（running）时到达的事件 → 进 pending 合并队列（同事件去重），
 *   超过 MAX_PENDING 丢最旧；
 * - 空闲时到达 → Start（立即执行）。
 * [next] 在当前执行结束后调用：把 pending 转为 list 清空队列，有则续跑（并刷新冷却起点），
 * 无则释放 running。
 */
class RuleGate {
    enum class Admit { Start, Queued, Dropped }

    private var running = false
    private var lastStartMs = Long.MIN_VALUE / 2
    private val pending = LinkedHashSet<DeviceEvent>()

    /**
     * @param cooldownMs 冷却毫秒（Time 规则传 0：闹钟调度已保证到点语义）
     */
    @Synchronized
    fun offer(event: DeviceEvent, nowMs: Long, cooldownMs: Long = 0L): Admit {
        if (nowMs - lastStartMs < cooldownMs) return Admit.Dropped
        if (running) {
            if (!pending.add(event)) return Admit.Queued
            if (pending.size > MAX_PENDING) pending.iterator().remove()
            return Admit.Queued
        }
        running = true
        lastStartMs = nowMs
        return Admit.Start
    }

    /** 当前执行结束：返回待跑事件（已按到达序），清空队列。 */
    @Synchronized
    fun next(nowMs: Long): List<DeviceEvent> {
        val queued = pending.toList()
        pending.clear()
        if (queued.isNotEmpty()) {
            lastStartMs = nowMs
        } else {
            running = false
        }
        return queued
    }

    /** 规则删除/重置：释放 running、清空队列。 */
    @Synchronized
    fun reset() {
        running = false
        pending.clear()
    }

    internal fun isRunning(): Boolean = running

    companion object {
        const val MAX_PENDING = 20
    }
}
