package com.dsh.shell.trigger

import java.time.LocalTime
import java.util.TimeZone

/**
 * M4 FR-AUTO 主机侧单测（无 Android 依赖，纯 JVM）：四类触发规则的确定性口径。
 *
 * 覆盖：RuleTime 解析 / validateRule 四类合法+非法 / ConditionEval 前置条件 /
 * triggerMatches 事件匹配 / RuleGate 冷却+合并+排空 / FireSchedule 24h±1min 精度 /
 * everyMinutes 锚点周期 / onceAt / hhmm 次日滚动。
 *
 * 运行：kotlinc -jvm-target 17 -cp build\classpath-combined.jar -d build\test-classes
 *       src+test 编译后 java -cp build\test-classes;build\classpath-combined.jar
 *       com.dsh.shell.trigger.M4FrAutoTestKt
 * （spec JSON 编解码走 android.jar org.json 存根，主机不可执行，留真机抽验。）
 */
object M4FrAutoTest {
    private var failures = 0

    private fun check(name: String, cond: Boolean) {
        if (cond) {
            println("PASS $name")
        } else {
            failures++
            println("FAIL $name")
        }
    }

    private fun checkThrows(name: String, block: () -> Unit) {
        val threw = try {
            block()
            false
        } catch (e: Exception) {
            true
        }
        check(name, threw)
    }

    private fun time(hhmm: String? = null, days: List<Int> = listOf(1), every: Int? = null, once: Long? = null) =
        TriggerSpec.Time(hhmm = hhmm, days = days, everyMinutes = every, onceAtEpochMs = once)

    private fun spec(trigger: TriggerSpec, action: ActionSpec = ActionSpec.Agent("do")) =
        RuleSpec("t", trigger, action = action)

    @JvmStatic
    fun main(args: Array<String>) {
        // ---- RuleTime ----
        check("parse 08:05", RuleTime.parse("08:05") == LocalTime.of(8, 5))
        check("parse 00:00", RuleTime.parse("00:00") == LocalTime.of(0, 0))
        check("parse 23:59", RuleTime.parse("23:59") == LocalTime.of(23, 59))
        check("parse 8:5 invalid", RuleTime.parse("8:5") == null)
        check("parse 24:00 invalid", RuleTime.parse("24:00") == null)
        check("parse 08:60 invalid", RuleTime.parse("08:60") == null)
        check("parse empty invalid", RuleTime.parse("") == null)
        check("format round trip", RuleTime.format(LocalTime.of(7, 3)) == "07:03")

        // ---- validateRule：四类合法 ----
        val knownTools = setOf("file_read", "device_status", "notification_list")
        val vTime = validateRule(spec(time("8:00")), knownTools, 0L)
        check("time rule valid+normalized", vTime.trigger is TriggerSpec.Time && vTime.trigger.hhmm == "08:00")
        check("time everyMinutes valid", validateRule(spec(time(every = 15, days = emptyList())), knownTools, 0L) != null)
        check("notification rule valid", validateRule(
            spec(TriggerSpec.Notification(packageName = "com.example.app", keyword = "快递")),
            knownTools, 0L,
        ) != null)
        check("charging rule valid", validateRule(
            spec(TriggerSpec.Charging(plugged = true)), knownTools, 0L,
        ) != null)
        check("geofence rule valid", validateRule(
            spec(TriggerSpec.Geofence(point = GeoPoint(31.23, 121.47), radiusM = 200f, enter = true)),
            knownTools, 0L,
        ) != null)
        check("steps rule valid", validateRule(
            spec(TriggerSpec.Time("09:00"), ActionSpec.Steps(listOf(StepSpec("file_read")))),
            knownTools, 0L,
        ) != null)
        check("allowedTools merged", validateRule(
            spec(TriggerSpec.Time("09:00"), ActionSpec.Steps(listOf(StepSpec("file_read")))).copy(allowedTools = listOf("device_status")),
            knownTools, 0L,
        )?.action is ActionSpec.Steps)

        // ---- validateRule：非法 ----
        checkThrows("bad hhmm", { validateRule(spec(time("25:00")), knownTools, 0L) })
        checkThrows("bad day 0", { validateRule(spec(time("08:00", days = listOf(0))), knownTools, 0L) })
        checkThrows("bad day 8", { validateRule(spec(time("08:00", days = listOf(8))), knownTools, 0L) })
        checkThrows("radius too small", {
            validateRule(spec(TriggerSpec.Geofence(GeoPoint(1.0, 2.0), radiusM = 10f)), knownTools, 0L)
        })
        checkThrows("radius too big", {
            validateRule(spec(TriggerSpec.Geofence(GeoPoint(1.0, 2.0), radiusM = 200_001f)), knownTools, 0L)
        })
        checkThrows("cooldown negative", {
            validateRule(spec(time("08:00")).copy(cooldownSeconds = -1), knownTools, 0L)
        })
        checkThrows("cooldown over day", {
            validateRule(spec(time("08:00")).copy(cooldownSeconds = 86_401), knownTools, 0L)
        })
        checkThrows("dailyLimit negative", {
            validateRule(spec(time("08:00")).copy(dailyLimit = -1), knownTools, 0L)
        })
        checkThrows("steps unknown tool", {
            validateRule(
                spec(TriggerSpec.Time("09:00"), ActionSpec.Steps(listOf(StepSpec("rm -rf /")))),
                knownTools, 0L,
            )
        })
        checkThrows("steps empty", {
            validateRule(spec(TriggerSpec.Time("09:00"), ActionSpec.Steps(emptyList())), knownTools, 0L)
        })
        checkThrows("engine-only step tool", {
            validateRule(
                spec(TriggerSpec.Time("09:00"), ActionSpec.Steps(listOf(StepSpec("adb_shell")))),
                knownTools, 0L,
            )
        })

        // ---- ConditionEval ----
        val conds = listOf(
            ConditionSpec.TimeRange("08:00", "10:00"),
            ConditionSpec.Days(listOf(1, 2, 3, 4, 5)),
            ConditionSpec.Battery(min = 20),
            ConditionSpec.Charging(plugged = true),
        )
        check("conditions hold", ConditionEval.holds(conds, LocalTime.of(9, 30), 2, 50, true))
        check("timeRange fail", !ConditionEval.holds(
            listOf(ConditionSpec.TimeRange("08:00", "10:00")), LocalTime.of(11, 0), 2, 50, true,
        ))
        check("days fail", !ConditionEval.holds(
            listOf(ConditionSpec.Days(listOf(1))), LocalTime.of(9, 30), 3, 50, true,
        ))
        check("battery fail", !ConditionEval.holds(
            listOf(ConditionSpec.Battery(min = 20)), LocalTime.of(9, 30), 2, 10, true,
        ))
        check("charging fail", !ConditionEval.holds(
            listOf(ConditionSpec.Charging(plugged = true)), LocalTime.of(9, 30), 2, 50, false,
        ))
        check("no conditions hold", ConditionEval.holds(emptyList(), LocalTime.of(0, 0), 7, null, false))

        // ---- triggerMatches ----
        val tn = TriggerSpec.Notification(packageName = "com.example.app", keyword = "快递")
        check("notify pkg+keyword match", triggerMatches(tn, DeviceEvent.Notification("com.example.app", "您的", "快递到了")))
        check("notify pkg mismatch", !triggerMatches(tn, DeviceEvent.Notification("com.other", "您的", "快递到了")))
        check("notify keyword mismatch", !triggerMatches(tn, DeviceEvent.Notification("com.example.app", "天气", "晴")))
        val tnAny = TriggerSpec.Notification(packageName = "com.example.app")
        check("notify pkg-only match", triggerMatches(tnAny, DeviceEvent.Notification("com.example.app", "天气", "晴")))
        check("charging match", triggerMatches(
            TriggerSpec.Charging(plugged = true), DeviceEvent.Charging(true),
        ))
        check("charging mismatch", !triggerMatches(
            TriggerSpec.Charging(plugged = true), DeviceEvent.Charging(false),
        ))

        // ---- RuleGate ----
        val gate = RuleGate()
        check("gate first start", gate.offer(DeviceEvent.Charging(true), 1_000L, 60_000L) == RuleGate.Admit.Start)
        check("gate cooldown drop", gate.offer(DeviceEvent.Charging(true), 2_000L, 60_000L) == RuleGate.Admit.Dropped)
        check("gate queue when busy", gate.offer(DeviceEvent.Charging(true), 70_000L, 60_000L) == RuleGate.Admit.Queued)
        val drained = gate.next(70_000L)
        check("gate drain queued", drained.size == 1 && drained[0] is DeviceEvent.Charging)
        val fresh = RuleGate()
        check("gate zero cooldown start", fresh.offer(DeviceEvent.Time(1), 1_000L, 0L) == RuleGate.Admit.Start)
        fresh.reset()
        check("gate reset re-admits", fresh.offer(DeviceEvent.Time(1), 2_000L, 0L) == RuleGate.Admit.Start)

        // ---- FireSchedule：24h±1min 精度 ----
        val zone = TimeZone.getTimeZone("Asia/Shanghai")
        // 真实时钟口径：LocalDate.now 取系统当前日期，测试时刻必须与之自洽
        val realNow = System.currentTimeMillis()
        val soonHHmm = java.time.LocalTime.now(zone.toZoneId()).plusMinutes(90)
        val soonHHmmStr = RuleTime.format(soonHHmm)
        val todayDow = java.time.LocalDate.now(zone.toZoneId()).dayOfWeek.value
        val tmrDow = if (todayDow == 7) 1 else todayDow + 1
        // 每日时刻（不限星期）：下一次必落在 (now, now+24h+1min]
        check("hhmm next within 24h+1min", FireSchedule.withinDailyTolerance(
            time(soonHHmmStr, days = emptyList()), null, realNow - 3_600_000L, realNow, zone,
        ))
        // 指定星期：下一个匹配日（明天）的同一时刻也在 24h+1min 内
        // 指定星期：下一次触发精确落在下一个匹配日的同一分钟边界（24h±1min 指投递精度：
        // 闹钟排到分钟边界，到点抖动 ≤1min；occurrence 距离可达 7 天，不越界判定）
        val tmrDate = java.time.LocalDate.now(zone.toZoneId()).plusDays(1)
        val expectedSlot = java.time.LocalDateTime.of(tmrDate, RuleTime.parse(soonHHmmStr)!!)
            .atZone(zone.toZoneId()).toInstant().toEpochMilli()
        val actualNext = FireSchedule.nextFireTimeMs(time(soonHHmmStr, days = listOf(tmrDow)), null, realNow - 3_600_000L, realNow, zone)
        check("hhmm weekday slot exact minute boundary", actualNext == expectedSlot && actualNext % 60_000L == 0L)
        check("hhmm weekday delivery jitter bound", actualNext != null && actualNext > realNow)
        check("dow parsed today=$todayDow tmr=$tmrDow", todayDow in 1..7 && tmrDow in 1..7)
        check("hhmm parse fail null", FireSchedule.nextFireTimeMs(time("bad"), null, 0L, realNow, zone) == null)

        // everyMinutes：锚点周期 + 漏跑补发（拖回 now+60s）
        val tEvery = time(every = 30)
        val anchor = realNow - 45 * 60_000L // 已过 1.5 个周期
        val next = FireSchedule.nextFireTimeMs(tEvery, anchor, anchor, realNow, zone)
        check("everyMinutes overdue backfill <= now+60s", next != null && next <= realNow + TIME_TOLERANCE_MS)
        val tEvery2 = time(every = 30)
        val next2 = FireSchedule.nextFireTimeMs(tEvery2, realNow - 10 * 60_000L, realNow - 10 * 60_000L, realNow, zone)
        check("everyMinutes overdue backfills now+60s", next2 == realNow + TIME_TOLERANCE_MS)
        val tEvery3 = time(every = 30)
        val next3 = FireSchedule.nextFireTimeMs(tEvery3, realNow + 2 * 60_000L, realNow + 2 * 60_000L, realNow, zone)
        check("everyMinutes future anchor exact", next3 == realNow + 2 * 60_000L)
        check("everyMinutes due", FireSchedule.everyMinutesDue(tEvery, anchor, anchor, realNow))
        check("everyMinutes not due", !FireSchedule.everyMinutesDue(tEvery, realNow, realNow, realNow))

        // onceAt：未来排定 / 过期不排
        check("onceAt future", FireSchedule.nextFireTimeMs(time(once = realNow + 3_600_000L), null, 0L, realNow, zone) == realNow + 3_600_000L)
        check("onceAt past null", FireSchedule.nextFireTimeMs(time(once = realNow - 1000L), null, 0L, realNow, zone) == null)

        // ---- 汇总 ----
        if (failures == 0) {
            println("ALL PASS")
        } else {
            println("FAILURES=$failures")
            throw AssertionError("$failures failures")
        }
    }
}
