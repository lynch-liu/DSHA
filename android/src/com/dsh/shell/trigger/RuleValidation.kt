package com.dsh.shell.trigger

import java.time.LocalTime
import java.util.TimeZone

/**
 * M4 FR-AUTO：规则校验与规范化（移植上游 `core/trigger/RuleValidation.kt` 判定口径）。
 *
 * 纯 Kotlin：主机侧 JVM 单测可直接编译运行。校验失败抛 [RuleSpecException]，
 * problems 为模型可读中文清单（与上游 problems 同构）。
 */
object RuleTime {
    /** 严格解析 "H:mm" / "HH:mm" / "H:mm:ss"；非法返回 null。 */
    fun parse(s: String?): LocalTime? {
        if (s.isNullOrBlank()) return null
        if (!s.trim().matches(Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$"))) return null
        val parts = s.trim().split(":")
        if (parts.size !in 2..3) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val sec = if (parts.size == 3) parts[2].toIntOrNull() ?: return null else 0
        if (h !in 0..23 || m !in 0..59 || sec !in 0..59) return null
        return LocalTime.of(h, m, sec)
    }

    /** 规范化为 "HH:mm"。 */
    fun format(t: LocalTime): String = "%02d:%02d".format(t.hour, t.minute)
}

/** 引擎侧工具禁止作为 Steps 直接调用（Root/ADB 通道不经 CapabilityHub 白名单）。 */
val ENGINE_ONLY_STEP_TOOLS: Set<String> = setOf("adb_shell", "termux_run")

/**
 * 校验 + 规范化一条规则。knownTools = CapabilityHub 已注册工具名集合；
 * now = 校验时刻（epoch ms，注入便于测试）。
 *
 * @return 规范化后的 copy（时间字段 HH:mm、allowedTools 合并去重）
 * @throws RuleSpecException problems 非空
 */
fun validateRule(
    spec: RuleSpec,
    knownTools: Set<String>,
    now: Long = System.currentTimeMillis(),
): RuleSpec {
    val problems = mutableListOf<String>()

    if (spec.name.isBlank()) problems += "规则名不能为空"

    val t = when (spec.trigger) {
        is TriggerSpec.Time -> {
            val at = spec.trigger.hhmm
            val every = spec.trigger.everyMinutes
            val once = spec.trigger.onceAtEpochMs
            val count = listOfNotNull(at, every, once).size
            if (count != 1) problems += "时间触发必须三选一（每日时刻 / 每 N 分钟 / 一次性时间），当前 $count 个"
            if (at != null && RuleTime.parse(at) == null) problems += "每日时刻格式非法：$at（应为 H:mm）"
            if (every != null && every < RuleSpec.MIN_EVERY_MINUTES) {
                problems += "每 N 分钟须 ≥ ${RuleSpec.MIN_EVERY_MINUTES} 分钟：$every"
            }
            if (once != null && once <= now) problems += "一次性时间须在未来：$once"
            if (spec.trigger.days.isNotEmpty() && at == null) {
                problems += "按星期触发只适用于每日时刻触发"
            }
            spec.trigger
        }
        is TriggerSpec.Notification -> {
            val pkg = spec.trigger.packageName?.trim().orEmpty()
            val kw = spec.trigger.keyword?.trim().orEmpty()
            if (pkg.isBlank() && kw.isBlank()) problems += "通知触发须指定应用包名或关键词"
            spec.trigger.copy(packageName = pkg.ifBlank { null }, keyword = kw.ifBlank { null })
        }
        is TriggerSpec.Charging -> spec.trigger
        is TriggerSpec.Geofence -> {
            val r = spec.trigger.radiusM
            if (r < 50f || r > 100_000f) problems += "地理围栏半径须在 50–100000 米：$r"
            spec.trigger
        }
    }

    val conditions = spec.conditions.mapNotNull { c ->
        when (c) {
            is ConditionSpec.TimeRange -> {
                if (RuleTime.parse(c.from) == null) problems += "条件时间范围起点非法：${c.from}"
                if (RuleTime.parse(c.to) == null) problems += "条件时间范围终点非法：${c.to}"
                c
            }
            is ConditionSpec.Days -> c
            is ConditionSpec.Battery -> {
                val lo = c.min ?: 0
                val hi = c.max ?: 100
                if (lo !in 0..100 || hi !in 0..100 || lo > hi) {
                    problems += "条件电量范围非法：min=${c.min} max=${c.max}"
                }
                c
            }
            is ConditionSpec.Charging -> c
        }
    }

    val action = when (val a = spec.action) {
        is ActionSpec.Agent -> {
            if (a.prompt.isBlank()) problems += "Agent 动作的 prompt 不能为空"
            a
        }
        is ActionSpec.Steps -> {
            if (a.steps.isEmpty()) problems += "Steps 动作至少一步"
            a.steps.forEachIndexed { i, s ->
                if (s.tool.isBlank()) problems += "第 ${i + 1} 步工具名为空"
                else if (s.tool !in knownTools) problems += "第 ${i + 1} 步工具未注册：${s.tool}"
                else if (s.tool in ENGINE_ONLY_STEP_TOOLS) problems += "第 ${i + 1} 步走引擎侧通道（不经能力白名单）：${s.tool}"
            }
            a
        }
    }

    if (spec.cooldownSeconds !in 0..RuleSpec.MAX_COOLDOWN_SECONDS) {
        problems += "冷却秒数须在 0–${RuleSpec.MAX_COOLDOWN_SECONDS}：${spec.cooldownSeconds}"
    }
    if (spec.dailyLimit < 0) problems += "每日上限不能为负：${spec.dailyLimit}"

    val normalizedTrigger = when (val tr = t) {
        is TriggerSpec.Time -> {
            val hhmm = RuleTime.parse(tr.hhmm)?.let { RuleTime.format(it) }
            tr.copy(hhmm = hhmm, days = tr.days.distinct().sorted())
        }
        else -> tr
    }
    val mergedTools = (spec.allowedTools + action.let { a ->
        when (a) {
            is ActionSpec.Steps -> a.steps.map { it.tool }
            is ActionSpec.Agent -> emptyList()
        }
    }).distinct()

    if (problems.isNotEmpty()) throw RuleSpecException(problems)
    return spec.copy(
        trigger = normalizedTrigger,
        conditions = conditions,
        action = action,
        allowedTools = mergedTools,
    )
}

/** 条件判定（纯函数：时间/星期/电量/充电状态全部注入，主机侧可测）。 */
object ConditionEval {
    /**
     * @param nowTime 当前时刻（HH:mm 口径）
     * @param dayOfWeek 星期 1..7（周一=1）
     * @param batteryPercent 电量 0..100（无数据传 null）
     * @param charging 是否充电中
     */
    fun holds(
        conditions: List<ConditionSpec>,
        nowTime: LocalTime,
        dayOfWeek: Int,
        batteryPercent: Int?,
        charging: Boolean,
    ): Boolean = conditions.all { c ->
        when (c) {
            is ConditionSpec.TimeRange -> {
                val from = RuleTime.parse(c.from) ?: return@all true
                val to = RuleTime.parse(c.to) ?: return@all true
                if (from <= to) nowTime in from..to else nowTime >= from || nowTime <= to
            }
            is ConditionSpec.Days -> c.days.contains(dayOfWeek)
            is ConditionSpec.Battery -> {
                val lo = c.min ?: 0
                val hi = c.max ?: 100
                batteryPercent != null && batteryPercent in lo..hi
            }
            is ConditionSpec.Charging -> charging == c.plugged
        }
    }
}

/** 事件匹配（移植上游 TriggerHub.matches 判定；ruleId 路由由 TriggerHub.onEvent 先行完成）。 */
fun triggerMatches(t: TriggerSpec, ev: DeviceEvent): Boolean = when (t) {
    is TriggerSpec.Time -> ev is DeviceEvent.Time
    is TriggerSpec.Notification -> when (ev) {
        is DeviceEvent.Notification -> {
            val pkg = t.packageName
            val kw = t.keyword
            (pkg == null || ev.packageName == pkg) &&
                (kw == null || (ev.title + " " + ev.text).contains(kw, ignoreCase = true))
        }
        else -> false
    }
    is TriggerSpec.Charging -> ev is DeviceEvent.Charging && ev.plugged == t.plugged
    is TriggerSpec.Geofence -> ev is DeviceEvent.Geofence && ev.entering == t.enter
}
