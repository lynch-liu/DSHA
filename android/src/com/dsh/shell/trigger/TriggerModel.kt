package com.dsh.shell.trigger

import org.json.JSONArray
import org.json.JSONObject

/**
 * M4 FR-AUTO：自动化规则模型（TriggerHub 平移，PRD 6.7 / 上游 TriggerHub 口径对齐）。
 *
 * 纯 Kotlin + org.json：主机侧 JVM 单测可直接编译运行（零 Android 依赖）。
 * 字段名与上游 `core/model/Rule.kt` 的 specJson 对齐（kind/at/days/everyMinutes/onceAtEpochMs/
 * packageName/keyword/connected/lat/lng/radiusM/enter/from/to/min/max/prompt/tool/args/
 * cooldownSeconds/dailyLimit），保证迁移与台账可比。
 */

/** 四类触发规则（PRD 口径；上游其余类型本卡不平移）。 */
enum class TriggerKind(val wire: String) {
    TIME("time"),
    NOTIFICATION("notification"),
    CHARGING("charging"),
    GEOFENCE("geofence"),
    ;

    companion object {
        fun fromWire(s: String?): TriggerKind? = entries.firstOrNull { it.wire == s }
    }
}

/** 地理坐标点（经纬度范围在构造期强制）。 */
data class GeoPoint(val lat: Double, val lng: Double) {
    init {
        require(lat in -90.0..90.0) { "lat out of range: $lat" }
        require(lng in -180.0..180.0) { "lng out of range: $lng" }
    }
}

/** 触发规格：四类（Time / Notification / Charging / Geofence）。 */
sealed class TriggerSpec {
    data class Time(
        val hhmm: String? = null,
        val days: List<Int> = emptyList(),
        val everyMinutes: Int? = null,
        val onceAtEpochMs: Long? = null,
    ) : TriggerSpec() {
        init {
            require(days.all { it in 1..7 }) { "days out of range: $days" }
            require(everyMinutes == null || everyMinutes >= RuleSpec.MIN_EVERY_MINUTES) {
                "everyMinutes < ${RuleSpec.MIN_EVERY_MINUTES}: $everyMinutes"
            }
        }
    }

    data class Notification(
        val packageName: String? = null,
        val keyword: String? = null,
    ) : TriggerSpec()

    data class Charging(val plugged: Boolean) : TriggerSpec()

    data class Geofence(
        val point: GeoPoint,
        val radiusM: Float = 200f,
        val enter: Boolean = true,
    ) : TriggerSpec() {
        init {
            require(radiusM in 50f..100_000f) { "radiusM out of range: $radiusM" }
        }
    }

    val kind: TriggerKind get() = when (this) {
        is Time -> TriggerKind.TIME
        is Notification -> TriggerKind.NOTIFICATION
        is Charging -> TriggerKind.CHARGING
        is Geofence -> TriggerKind.GEOFENCE
    }
}

/** 触发前置条件（全部满足才执行）。 */
sealed class ConditionSpec {
    data class TimeRange(val from: String, val to: String) : ConditionSpec()

    data class Days(val days: List<Int>) : ConditionSpec() {
        init {
            require(days.all { it in 1..7 }) { "days out of range: $days" }
        }
    }

    data class Battery(val min: Int? = null, val max: Int? = null) : ConditionSpec() {
        init {
            val lo = min ?: 0
            val hi = max ?: 100
            require(lo in 0..100 && hi in 0..100 && lo <= hi) { "battery range invalid: min=$min max=$max" }
        }
    }

    data class Charging(val plugged: Boolean) : ConditionSpec()
}

/** 动作规格：Agent（引擎会话）或 Steps（设备工具逐步）。 */
sealed class ActionSpec {
    data class Agent(val prompt: String) : ActionSpec()

    data class Steps(val steps: List<StepSpec>) : ActionSpec() {
        init {
            require(steps.isNotEmpty()) { "steps must not be empty" }
        }
    }
}

/** 一步设备工具调用（tool 必须在 CapabilityHub 已注册工具内）。 */
data class StepSpec(val tool: String, val args: JSONObject? = null)

/** 规则本体。 */
data class RuleSpec(
    val name: String,
    val trigger: TriggerSpec,
    val conditions: List<ConditionSpec> = emptyList(),
    val action: ActionSpec,
    val allowedTools: List<String> = emptyList(),
    val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS,
    val dailyLimit: Int = DEFAULT_DAILY_LIMIT,
) {
    companion object {
        const val DEFAULT_COOLDOWN_SECONDS = 60
        const val DEFAULT_DAILY_LIMIT = 50
        const val MAX_COOLDOWN_SECONDS = 86_400
        const val MIN_EVERY_MINUTES = 1
    }
}

/** 规则入库失败/不合法：problems 是模型可读的中文问题清单。 */
class RuleSpecException(val problems: List<String>) : Exception(problems.joinToString("; "))

/** 门禁环 24h±1min 精度口径：时间规则容差（漏跑补发窗口）。 */
const val TIME_TOLERANCE_MS = 60_000L

/** 设备事件（触发引擎入参）。 */
sealed class DeviceEvent {
    data class Time(val ruleId: Long) : DeviceEvent()
    data class Notification(val packageName: String, val title: String, val text: String) : DeviceEvent()
    data class Charging(val plugged: Boolean) : DeviceEvent()
    data class Geofence(val ruleId: Long, val entering: Boolean) : DeviceEvent()
}

// ---- JSON 编解码（specJson 口径） ----

internal fun triggerToJson(t: TriggerSpec): JSONObject = when (t) {
    is TriggerSpec.Time -> JSONObject().apply {
        put("kind", "time")
        put("at", t.hhmm)
        put("days", JSONArray(t.days.map { it }))
        put("everyMinutes", t.everyMinutes)
        put("onceAtEpochMs", t.onceAtEpochMs)
    }
    is TriggerSpec.Notification -> JSONObject().apply {
        put("kind", "notification")
        put("packageName", t.packageName)
        put("keyword", t.keyword)
    }
    is TriggerSpec.Charging -> JSONObject().apply {
        put("kind", "charging")
        put("connected", t.plugged)
    }
    is TriggerSpec.Geofence -> JSONObject().apply {
        put("kind", "geofence")
        put("lat", t.point.lat)
        put("lng", t.point.lng)
        put("radiusM", t.radiusM)
        put("enter", t.enter)
    }
}

/** everyMinutes 容错解析：缺失/非法 → null（Time 触发器按 hhmm/onceAtEpochMs 正常语义处理）。
 *  非法值（< 1、非数字、布尔等）不抛异常——记 warning 后忽略（t31 真机：手工 DB 插入
 *  带 everyMinutes 的 spec 曾致整条解析链崩溃，自动化同步全灭）。 */
private fun parseEveryMinutes(o: JSONObject, warnings: MutableList<String>?): Int? {
    if (!o.has("everyMinutes")) return null
    val raw = o.get("everyMinutes")
    val value = when (raw) {
        is Number -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    }
    if (value == null || value < RuleSpec.MIN_EVERY_MINUTES) {
        val shown = raw?.toString() ?: "null"
        val msg = "everyMinutes 非法（$shown）：已忽略，规则按 hhmm/onceAtEpochMs 语义处理"
        warnings?.add(msg)
        if (warnings == null) System.err.println(msg)
        return null
    }
    return value
}

internal fun triggerFromJson(o: JSONObject, warnings: MutableList<String>? = null): TriggerSpec {
    val kind = o.optString("kind")
    return when (kind) {
        "time" -> TriggerSpec.Time(
            hhmm = o.optString("at").takeIf { it.isNotEmpty() },
            days = (o.optJSONArray("days")?.let { a -> (0 until a.length()).map { a.getInt(it) } } ?: emptyList()),
            everyMinutes = parseEveryMinutes(o, warnings),
            onceAtEpochMs = o.optLong("onceAtEpochMs").takeIf { o.has("onceAtEpochMs") },
        )
        "notification" -> TriggerSpec.Notification(
            packageName = o.optString("packageName").takeIf { it.isNotEmpty() },
            keyword = o.optString("keyword").takeIf { it.isNotEmpty() },
        )
        "charging" -> TriggerSpec.Charging(o.optBoolean("connected"))
        "geofence" -> TriggerSpec.Geofence(
            point = GeoPoint(o.getDouble("lat"), o.getDouble("lng")),
            radiusM = o.optDouble("radiusM").takeIf { it.isNaN() }?.toFloat() ?: 200f,
            enter = o.optBoolean("enter") ?: true,
        )
        else -> throw RuleSpecException(listOf("unknown trigger kind: $kind"))
    }
}

internal fun conditionsToJson(list: List<ConditionSpec>): JSONArray = JSONArray().apply {
    list.forEach { c ->
        when (c) {
            is ConditionSpec.TimeRange -> put(JSONObject().apply {
                put("kind", "timeRange"); put("from", c.from); put("to", c.to)
            })
            is ConditionSpec.Days -> put(JSONObject().apply {
                put("kind", "days"); put("days", JSONArray(c.days.map { it }))
            })
            is ConditionSpec.Battery -> put(JSONObject().apply {
                put("kind", "battery"); put("min", c.min); put("max", c.max)
            })
            is ConditionSpec.Charging -> put(JSONObject().apply {
                put("kind", "charging"); put("plugged", c.plugged)
            })
        }
    }
}

internal fun conditionsFromJson(a: JSONArray): List<ConditionSpec> =
    (0 until a.length()).map { o ->
        val json = a.getJSONObject(o)
        when (json.optString("kind")) {
            "timeRange" -> ConditionSpec.TimeRange(json.getString("from"), json.getString("to"))
            "days" -> ConditionSpec.Days(
                (json.optJSONArray("days") ?: JSONArray()).let { arr -> (0 until arr.length()).map { arr.getInt(it) } },
            )
            "battery" -> ConditionSpec.Battery(
                min = json.optInt("min").takeIf { json.has("min") },
                max = json.optInt("max").takeIf { json.has("max") },
            )
            "charging" -> ConditionSpec.Charging(json.optBoolean("plugged"))
            else -> throw RuleSpecException(listOf("unknown condition kind: ${json.optString("kind")}"))
        }
    }

internal fun actionToJson(a: ActionSpec): JSONObject = when (a) {
    is ActionSpec.Agent -> JSONObject().apply {
        put("kind", "agent"); put("prompt", a.prompt)
    }
    is ActionSpec.Steps -> JSONObject().apply {
        put("kind", "steps")
        put("steps", JSONArray().apply {
            a.steps.forEach { s -> put(JSONObject().apply {
                put("tool", s.tool); put("args", s.args)
            }) }
        })
    }
}

internal fun actionFromJson(o: JSONObject): ActionSpec = when (o.optString("kind")) {
    "agent" -> ActionSpec.Agent(o.getString("prompt"))
    "steps" -> ActionSpec.Steps(
        (0 until o.getJSONArray("steps").length()).map { i ->
            val s = o.getJSONArray("steps").getJSONObject(i)
            StepSpec(s.getString("tool"), s.optJSONObject("args") ?: JSONObject())
        },
    )
    else -> throw RuleSpecException(listOf("unknown action kind: ${o.optString("kind")}"))
}

/** specJson 序列化（入库口径，与上游 specJson 列同构）。 */
fun RuleSpec.toSpecJson(): String = JSONObject().apply {
    put("name", name)
    put("trigger", triggerToJson(trigger))
    put("conditions", conditionsToJson(conditions))
    put("action", actionToJson(action))
    put("allowedTools", JSONArray(allowedTools))
    put("cooldownSeconds", cooldownSeconds)
    put("dailyLimit", dailyLimit)
}.toString()

/** specJson 反序列化（入库读取口径）。warnings 非空时收集容错告警（调用方决定去向）。 */
fun RuleSpec.Companion.fromSpecJson(text: String, warnings: MutableList<String>? = null): RuleSpec {
    val root = org.json.JSONObject(text)
    return RuleSpec(
        name = root.getString("name"),
        trigger = triggerFromJson(root.getJSONObject("trigger"), warnings),
        conditions = conditionsFromJson(root.optJSONArray("conditions") ?: JSONArray()),
        action = actionFromJson(root.getJSONObject("action")),
        allowedTools = root.optJSONArray("allowedTools")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
        cooldownSeconds = root.optInt("cooldownSeconds", RuleSpec.DEFAULT_COOLDOWN_SECONDS),
        dailyLimit = root.optInt("dailyLimit", RuleSpec.DEFAULT_DAILY_LIMIT),
    )
}
