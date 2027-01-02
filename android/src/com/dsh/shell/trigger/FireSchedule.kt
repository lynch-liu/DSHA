package com.dsh.shell.trigger

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.TimeZone

/**
 * M4 FR-AUTO：时间规则调度（24h±1min 精度口径，纯 Kotlin 可 JVM 单测）。
 *
 * 精度口径（与上游 TriggerHub.nextFire 同语义）：
 * - 每日时刻（hhmm）：闹钟精确排到该分钟边界（setExactAndAllowWhileIdle），
 *   到点投递抖动落在 ±1 分钟内（TIME_TOLERANCE_MS）；
 * - 每 N 分钟：以 lastFiredAt ?: createdAt 为锚点按周期推进，已到期（漏跑）拖回
 *   now+60s 内补发——补发窗口 ≤1 分钟，不静默丢；
 * - 一次性（onceAtEpochMs）：未来时刻原样排；已过期不排（漏跑由 sync 补发窗口处理）。
 *
 * [zone] 注入便于主机侧单测固定时区。
 */
object FireSchedule {
    private const val SCAN_DAYS = 8

    /**
     * 下次触发时刻（epoch ms）；无有效触发返回 null。
     *
     * @param skipBeforeMs 已触发槽的下界（闹钟触发后重排时传 now，防止同一槽双发）
     */
    fun nextFireTimeMs(
        t: TriggerSpec.Time,
        lastFiredAt: Long?,
        createdAt: Long,
        now: Long,
        zone: TimeZone = TimeZone.getDefault(),
        skipBeforeMs: Long? = null,
    ): Long? {
        t.onceAtEpochMs?.let { once ->
            return if (once > now && (skipBeforeMs == null || once > skipBeforeMs)) once else null
        }
        t.everyMinutes?.let { m ->
            val period = m.coerceAtLeast(RuleSpec.MIN_EVERY_MINUTES) * 60_000L
            val anchor = lastFiredAt?.takeIf { it > 0 } ?: createdAt
            if (anchor <= 0L) return null
            val k = ((now - anchor).coerceAtLeast(0L) / period).toLong()
            val candidate = anchor + k * period
            return if (candidate <= now) now + TIME_TOLERANCE_MS else candidate
        }
        val at = RuleTime.parse(t.hhmm) ?: return null
        val today = LocalDate.now(zone.toZoneId())
        for (d in 0 until SCAN_DAYS) {
            val date = today.plusDays(d.toLong())
            if (t.days.isNotEmpty() && !t.days.toSet().contains(date.dayOfWeek.getValue())) continue
            val slot = LocalDateTime.of(date, at).atZone(zone.toZoneId()).toInstant().toEpochMilli()
            if (slot > now && (skipBeforeMs == null || slot > skipBeforeMs)) return slot
        }
        return null
    }

    /** 每 N 分钟周期是否已到期（AlarmManager 轮询兜底口径）。 */
    fun everyMinutesDue(t: TriggerSpec.Time, lastFiredAt: Long?, createdAt: Long, now: Long): Boolean {
        val m = t.everyMinutes ?: return false
        val period = m.coerceAtLeast(RuleSpec.MIN_EVERY_MINUTES) * 60_000L
        val anchor = lastFiredAt?.takeIf { it > 0 } ?: createdAt
        if (anchor <= 0L) return true
        return now - anchor >= period
    }

    /** 24h±1min 精度自检：每日时刻规则（不限星期）下下一次触发落在 (now, now + 24h + 1min]；
     *  限星期的规则 occurrence 可达 7 天，精度口径是"精确排到分钟边界 + 投递抖动 ≤1min"，
     *  用 nextFireTimeMs 与期望槽位逐毫秒相等来验证。 */
    fun withinDailyTolerance(t: TriggerSpec.Time, lastFiredAt: Long?, createdAt: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): Boolean {
        val next = nextFireTimeMs(t, lastFiredAt, createdAt, now, zone) ?: return false
        return next > now && next <= now + 24 * 3_600_000L + TIME_TOLERANCE_MS
    }
}
