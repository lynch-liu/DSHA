package com.dsh.shell.trigger

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * M4 FR-AUTO：自动化引擎（移植上游 `core/trigger/TriggerHub.kt` 核心，壳侧 Kotlin 口径）。
 *
 * 规则生命周期：create/update/delete/setEnabled（先 [validateRule] 后入库）→ sync()
 * （缓存启用规则 → 取消旧闹钟 → 重排 Time 闹钟 → 注册地理围栏 → 缺前置可见）。
 * 事件路由：onEvent（四类：闹钟时间 / 通知（监听器喂入）/ 充电广播 / 围栏广播）。
 * 执行：fire → [RuleGate] 门禁（冷却/合并）→ 日限拦截 → 条件判定 → Steps 走
 * CapabilityTools（能力白名单）/ Agent 走引擎 HTTP session.create+prompt → 结果落
 * rule_runs + 通知可见（仅真实执行 outcome 推通知；门禁拒绝 dropped/condition_unmet/
 * daily_limit 静默留 Log.i，漏跑原因在 rule_runs 可见）。
 */
object TriggerHub {
    private const val TAG = "TriggerHub"
    private const val CHANNEL_ID = "automation"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var store: RuleStore? = null

    @Volatile
    private var enginePort: Int = 0

    private val gates = ConcurrentHashMap<Long, RuleGate>()
    private val armed = ConcurrentHashMap<Long, Long>()

    /**
     * t31 F1：规则执行器。触发链（TriggerReceiver.onReceive / 通知监听回调）跑在
     * 主线程，规则执行含引擎 HTTP（铸 cookie + session.create + session.prompt），
     * 主线程 HTTP 会 NetworkOnMainThreadException（被 engineAuthCookie 的
     * runCatching 吞成 engine_token_unavailable → agent 腿断）。执行段整体提交到
     * 后台单线程串行：同规则串行（合并队列语义不变），跨规则也串行（避免并发打
     * 坏引擎 RPC），daemon 线程不阻塞进程退出。
     */
    private val runExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "trigger-run").apply { isDaemon = true }
    }

    fun init(context: Context, ruleStore: RuleStore, port: () -> Int = { enginePort }) {
        appContext = context.applicationContext
        store = ruleStore
        enginePort = port()
    }

    /** 广播冷启动兜底：未初始化时用当前上下文初始化（端口取 EngineService 当前值）。 */
    fun initIfNeeded(context: Context) {
        if (appContext == null) {
            init(context, RuleStore(context), { com.dsh.shell.EngineService.currentEnginePort })
        }
    }

    /** 引擎 listen 成功（EngineService 接线）：刷新端口并重排闹钟。 */
    fun onEngineListening(port: Int) {
        enginePort = port
        sync()
    }

    /** 引擎死亡（EngineService 接线）：端口清零，后续 Agent 动作落 engine_offline。 */
    fun onEngineStopped() {
        enginePort = 0
    }

    // ---- 规则 CRUD（先校验后入库） ----

    fun create(spec: RuleSpec): Long {
        val ctx = appContext ?: throw IllegalStateException("TriggerHub 未初始化")
        val normalized = validateRule(spec, knownTools(), System.currentTimeMillis())
        val id = store!!.insert(normalized)
        Log.i(TAG, "rule created id=$id name=${normalized.name}")
        sync()
        return id
    }

    fun update(id: Long, spec: RuleSpec, enabled: Boolean) {
        val normalized = validateRule(spec, knownTools(), System.currentTimeMillis())
        store!!.update(id, normalized, enabled)
        gates.remove(id)?.reset()
        Log.i(TAG, "rule updated id=$id name=${normalized.name}")
        sync()
    }

    fun setEnabled(id: Long, enabled: Boolean) {
        store!!.setEnabled(id, enabled)
        if (!enabled) gates.remove(id)?.reset()
        Log.i(TAG, "rule id=$id enabled=$enabled")
        sync()
    }

    fun delete(id: Long) {
        store!!.delete(id)
        gates.remove(id)?.reset()
        Log.i(TAG, "rule deleted id=$id")
        sync()
    }

    /** UI 口径：规则 + 缺前置 + 降级提示 + 最近一次执行。 */
    fun rulesWithMeta(): List<RuleView> {
        val st = store ?: return emptyList()
        return st.all().map { r ->
            RuleView(
                record = r,
                missing = missingPrerequisites(r.spec),
                caveats = caveats(r.spec),
                lastRun = st.runs(r.id, 1).firstOrNull(),
            )
        }
    }

    fun runs(id: Long): List<RuleRunRecord> = store?.runs(id) ?: emptyList()

    // ---- 调度 ----

    /** 重排全部启用规则的闹钟/围栏（开机、引擎 listen、规则变更后调用）。 */
    fun sync() {
        val ctx = appContext ?: return
        val st = store ?: return
        val now = System.currentTimeMillis()
        val enabled = st.all().filter { it.enabled }
        cancelAllAlarms(ctx)
        armed.clear()
        for (r in enabled) {
            when (val t = r.spec.trigger) {
                is TriggerSpec.Time -> {
                    val next = FireSchedule.nextFireTimeMs(t, r.lastFiredAt, r.createdAt, now)
                    if (next != null) {
                        scheduleAlarm(ctx, r.id, next)
                        armed[r.id] = next
                    } else {
                        Log.w(TAG, "rule id=${r.id}: no future fire time (time trigger in the past?)")
                    }
                }
                is TriggerSpec.Geofence -> registerGeofence(ctx, r)
                else -> Unit
            }
        }
        Log.i(TAG, "sync: ${enabled.size} enabled rule(s), alarms armed=${armed.size}")
    }

    private fun scheduleAlarm(ctx: Context, ruleId: Long, atMs: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarmIntent(ctx, ruleId)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
                Log.w(TAG, "rule id=$ruleId: exact alarms unavailable, inexact alarm at " + atMs)
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "rule id=$ruleId: exact alarm denied, falling back: ${e.message}")
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) }
        }
    }

    private fun alarmIntent(ctx: Context, ruleId: Long): PendingIntent =
        PendingIntent.getBroadcast(
            ctx,
            ruleId.toInt(),
            Intent(ctx, TriggerReceiver::class.java).setAction(TriggerReceiver.ACTION_TIME)
                .putExtra(TriggerReceiver.EXTRA_RULE_ID, ruleId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun cancelAllAlarms(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        for ((ruleId, _) in armed) {
            runCatching { am.cancel(alarmIntent(ctx, ruleId)) }
        }
    }

    private fun registerGeofence(ctx: Context, r: RuleRecord) {
        val t = r.spec.trigger as TriggerSpec.Geofence
        if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "rule id=${r.id}: geofence not registered (location permission missing)")
            return
        }
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx,
            r.id.toInt(),
            Intent(ctx, TriggerReceiver::class.java).setAction(TriggerReceiver.ACTION_GEOFENCE)
                .putExtra(TriggerReceiver.EXTRA_RULE_ID, r.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        runCatching {
            lm.addProximityAlert(t.point.lat, t.point.lng, t.radiusM, -1, pi)
            Log.i(TAG, "rule id=${r.id}: geofence armed (${t.point.lat},${t.point.lng} r=${t.radiusM}m enter=${t.enter})")
        }.onFailure { Log.w(TAG, "rule id=${r.id}: geofence register failed: ${it.message}") }
    }

    // ---- 事件路由 ----

    /** 通知类事件源（DshNotificationListener 接线）。 */
    fun notificationPosted(packageName: String, title: String, text: String) {
        onEvent(DeviceEvent.Notification(packageName, title, text))
    }

    fun onEvent(ev: DeviceEvent) {
        val st = store ?: run {
            Log.w(TAG, "event ${ev.javaClass.simpleName}: TriggerHub 未初始化（进程未起）")
            return
        }
        when (ev) {
            is DeviceEvent.Time -> fireById(st, ev.ruleId, ev, afterEvent = true)
            is DeviceEvent.Charging -> {
                // t46：按 TriggerSpec.Charging.plugged 过滤（connected=true 仅插入时 fire，
                // connected=false 仅拔出时 fire）——旧实现忽略 plugged，任何充电事件让所有
                // 充电规则 fire（与 Notification 分支同口径走 triggerMatches）。
                for (r in st.all()) {
                    if (!r.enabled) continue
                    if (r.spec.trigger is TriggerSpec.Charging &&
                        triggerMatches(r.spec.trigger, ev)
                    ) {
                        fireById(st, r.id, ev)
                    }
                }
            }
            is DeviceEvent.Geofence -> fireById(st, ev.ruleId, ev)
            is DeviceEvent.Notification -> {
                for (r in st.all()) {
                    if (!r.enabled) continue
                    if (r.spec.trigger is TriggerSpec.Notification &&
                        triggerMatches(r.spec.trigger, ev)
                    ) {
                        fireById(st, r.id, ev)
                    }
                }
            }
        }
    }

    private fun fireById(st: RuleStore, ruleId: Long, ev: DeviceEvent, afterEvent: Boolean = false) {
        val rec = st.get(ruleId) ?: run {
            Log.w(TAG, "event for unknown rule id=$ruleId")
            return
        }
        if (!rec.enabled) return
        val now = System.currentTimeMillis()
        val gate = gates.computeIfAbsent(ruleId) { RuleGate() }
        val cooldownMs = if (ev is DeviceEvent.Time) 0L else rec.spec.cooldownSeconds * 1000L
        val admit = gate.offer(ev, now, cooldownMs)
        when (admit) {
            RuleGate.Admit.Dropped -> {
                st.insertRun(ruleId, now, null, "dropped:冷却期内（cooldown ${rec.spec.cooldownSeconds}s）")
                notifyOutcome(rec, "dropped:冷却期内")
            }
            RuleGate.Admit.Queued -> Log.i(TAG, "rule id=$ruleId: event queued (rule busy)")
            RuleGate.Admit.Start -> {}
        }
        if (admit == RuleGate.Admit.Start) {
            // 执行段整体移入后台（见 runExecutor 注释）：主线程只做门禁与调度登记。
            runExecutor.execute {
                val outcome = runRule(rec, ev)
                st.insertRun(ruleId, now, sessionIdOf(ruleId, now), outcome)
                notifyOutcome(rec, outcome)
                // 排空合并队列（上游 next 口径）
                gate.next(System.currentTimeMillis()).forEach { queued ->
                    val o = runRule(rec, queued)
                    st.insertRun(ruleId, System.currentTimeMillis(), sessionIdOf(ruleId, System.currentTimeMillis()), o)
                    notifyOutcome(rec, o)
                }
                if (afterEvent && rec.spec.trigger is TriggerSpec.Time) {
                    val t = rec.spec.trigger as TriggerSpec.Time
                    val next = FireSchedule.nextFireTimeMs(t, System.currentTimeMillis(), rec.createdAt, System.currentTimeMillis(), skipBeforeMs = now)
                    if (next != null) {
                        appContext?.let { scheduleAlarm(it, ruleId, next); armed[ruleId] = next }
                    }
                }
            }
        }
    }

    private fun runRule(rec: RuleRecord, ev: DeviceEvent): String {
        val ctx = appContext ?: return "no_context:TriggerHub 未初始化"
        val spec = rec.spec
        val now = System.currentTimeMillis()
        if (store!!.runsSince(rec.id, now - 24 * 3_600_000L) >= spec.dailyLimit) {
            return "daily_limit:已达每日上限 ${spec.dailyLimit}"
        }
        val battery = currentBattery(ctx)
        if (!ConditionEval.holds(
                spec.conditions,
                LocalTime.now(),
                LocalDate.now().dayOfWeek.getValue(),
                battery?.first,
                battery?.second == true,
            )
        ) {
            return "condition_unmet:前置条件未满足"
        }
        return when (val a = spec.action) {
            is ActionSpec.Steps -> runSteps(ctx, rec, a)
            is ActionSpec.Agent -> runAgent(ctx, rec, a, ev)
        }
    }

    /** Steps：逐步走 CapabilityTools（能力白名单 + FR-CAP-3 预算/取消语义）。 */
    private fun runSteps(ctx: Context, rec: RuleRecord, a: ActionSpec.Steps): String {
        val registry = com.dsh.shell.CallRegistry()
        val sessionId = sessionIdOf(rec.id, System.currentTimeMillis())
        for ((i, step) in a.steps.withIndex()) {
            val callId = "auto${rec.id}_step${i}"
            val job = registry.begin(sessionId, callId, step.tool, STEP_TIMEOUT_MS) { call ->
                com.dsh.shell.CapabilityTools.dispatch(ctx, step.tool, step.args, call)
            }
            if (!job.await(registry.budgetOf(STEP_TIMEOUT_MS))) {
                job.cancel("deadline ${registry.budgetOf(STEP_TIMEOUT_MS)}ms expired")
                return "step_failed:第 ${i + 1} 步（${step.tool}）超时未答"
            }
            val outcome = job.outcome() ?: return "step_failed:第 ${i + 1} 步（${step.tool}）无结果"
            if (!outcome.ok) {
                val code = outcome.code ?: "failed"
                return "step_failed:第 ${i + 1} 步（${step.tool}）失败 code=$code ${outcome.text.lineSequence().firstOrNull()?.take(200)}"
            }
        }
        store?.setLastFired(rec.id, System.currentTimeMillis())
        return "started:${a.steps.size} 步全部成功"
    }

    /** Agent：引擎 HTTP session.create + session.prompt（无人值守白名单口径）。 */
    private fun runAgent(ctx: Context, rec: RuleRecord, a: ActionSpec.Agent, ev: DeviceEvent): String {
        val port = enginePort
        if (port == 0) return "engine_offline:引擎未运行，规则未执行"
        val header = "[Automation \"${rec.spec.name}\" triggered by ${evSummary(ev)}]"
        // t35 F2：session.create 按 typer descriptor 组装请求体（sessionId + cwd 双必填，
        // extraFields=false）——空 body 在真机 gateway 报 arguments-invalid: missing "request"。
        return EngineAutomationApi.prompt(port, "$header\n${a.prompt}", ctx.filesDir.absolutePath)
    }

    private fun evSummary(ev: DeviceEvent): String = when (ev) {
        is DeviceEvent.Time -> "时间闹钟"
        is DeviceEvent.Notification -> "通知（${ev.packageName}）"
        is DeviceEvent.Charging -> if (ev.plugged) "充电插入" else "充电拔出"
        is DeviceEvent.Geofence -> if (ev.entering) "进入围栏" else "离开围栏"
    }

    private fun sessionIdOf(ruleId: Long, now: Long): String = "auto:$ruleId:$now:${UUID.randomUUID().toString().substring(0, 8)}"

    private fun currentBattery(ctx: Context): Pair<Int, Boolean>? {
        return runCatching {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
            val b = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val plugged = bm.isCharging
            b to plugged
        }.getOrNull()
    }

    private fun notifyOutcome(rec: RuleRecord, outcome: String) {
        // t47/t48 通知轰炸（qa2 ROUND9/ROUND11）：门禁拒绝类 outcome（dropped/daily_limit/
        // condition_unmet）静默只留 Log.i——插着电时系统每 1-20s 广播一次 BATTERY_CHANGED，
        // 日限耗尽后每条广播都走 daily_limit 拒绝，无差别推送即轰炸。只对真实执行 outcome
        // （started/step_failed/engine_offline/agent_failed）推通知。
        if (outcome.startsWith("dropped") ||
            outcome.startsWith("daily_limit") ||
            outcome.startsWith("condition_unmet")
        ) {
            Log.i(TAG, "rule id=${rec.id} outcome: $outcome (silent: gate rejection)")
            return
        }
        val ctx = appContext ?: return
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "自动化", NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
            val notif = Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_agenda)
                .setContentTitle("自动化 · ${rec.spec.name}")
                .setContentText(outcome)
                .setAutoCancel(true)
                .build()
            nm.notify((rec.id % 0x7FFFFFFF).toInt(), notif)
            Log.i(TAG, "rule id=${rec.id} outcome: $outcome")
        }.onFailure { Log.w(TAG, "automation notification failed: ${it.message}") }
    }

    private fun knownTools(): Set<String> =
        appContext?.let { runCatching { com.dsh.shell.CapabilityHub.toolNames() }.getOrNull() }?.toSet() ?: emptySet()

    /** 缺前置（地理围栏需定位权限；通知触发需通知使用权）。 */
    fun missingPrerequisites(spec: RuleSpec): List<String> {
        val ctx = appContext ?: return emptyList()
        val missing = mutableListOf<String>()
        if (spec.trigger is TriggerSpec.Geofence &&
            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            missing += "定位权限未授予：地理围栏无法注册"
        }
        if (spec.trigger is TriggerSpec.Notification && !NotificationAccess.isEnabled(ctx)) {
            missing += "通知使用权未授予：通知触发收不到事件"
        }
        return missing
    }

    /** 降级提示（UI 可见口径）。 */
    fun caveats(spec: RuleSpec): List<String> {
        val ctx = appContext
        val caveats = mutableListOf<String>()
        if (spec.trigger is TriggerSpec.Time && ctx != null) {
            val am = ctx.getSystemService(AlarmManager::class.java)
            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
                caveats += "系统未授予精确闹钟：时间触发降级为非精确闹钟（可能延迟数分钟）"
            }
        }
        (spec.trigger as? TriggerSpec.Time)?.everyMinutes?.let { m ->
            if (m < 15) caveats += "每 $m 分钟 < 15 分钟：系统对后台任务可能限流"
        }
        return caveats
    }

    private const val STEP_TIMEOUT_MS = 30_000L

    data class RuleView(
        val record: RuleRecord,
        val missing: List<String>,
        val caveats: List<String>,
        val lastRun: RuleRunRecord?,
    )
}

/** 引擎 HTTP 会话 API（session.create + session.prompt，dsh client/connection RPC 口径）。 */
internal object EngineAutomationApi {
    private const val TAG = "TriggerHub"
    private const val TIMEOUT_MS = 30_000
    private const val AUTH_TIMEOUT_MS = 5_000

    /**
     * 新建会话并发出 prompt；返回 outcome 字符串（started:<sessionId> / agent_failed:<原因>）。
     * 引擎在线但 RPC 失败 → agent_failed（不静默）。
     *
     * t20/t22/t35（旧引擎口径）：GET /?token=.. → 303 + Set-Cookie（v1 浏览器会话），
     * POST /api/session.create 平铺 body。
     *
     * t37（0.4.0-rc.1 引擎口径变更，PC 对设备引擎实测）：
     *  - 认证：GET /connect?token=.. → 302 + Set-Cookie v2（API operator cookie，
     *    authority 口径与请求 Host 一致）；旧 v1 浏览器 cookie 打 /api 一律 401。
     *  - 路由：/api/session.create 已不存在（404）；新路由 /api/session/create +
     *    /api/session/prompt，JSON-RPC 信封 {type:"client-request", rpcId, method,
     *    payload:{args:{request:{...}}}}。
     *  - session/create 的 request：{sessionId, cwd}；session/prompt 的 request：
     *    {requestId, sessionId, mode:"queue", content:[{type:"text",text}]}
     *    （requestId 为必填，缺则 boundary validation 失败）。
     */
    fun prompt(port: Int, text: String, cwd: String): String {
        val origin = engineOrigin(port)
        val cookie = engineAuthCookie(port, origin) ?: run {
            Log.w(TAG, "agent action: engine auth cookie unavailable (entryUrl 无 token 或取 cookie 失败)")
            return "agent_failed:engine_token_unavailable:取引擎认证 cookie 失败"
        }
        // t22：POST 基址与铸 cookie 的 origin 同源——LAN 开启时引擎绑定所选 IP，
        // 铸出的 cookie 授权方（authority）是该 IP:port；仍打 127.0.0.1 会因
        // Host 头不一致 401（Cookie 名 = dsh-auth-<sha256(authority)>）。
        // t31：base 必须是 origin 本身——URL(base, "/session/create") 会整体替换
        // base 的 path（Java URL 相对解析对绝对路径引用不拼接），请求会打到
        // origin/session/create（无 /api）→ 405 → postJson 解析失败「无响应」。
        // 故 base=origin，endpoint 自带 /api 前缀。
        val base = URL(origin)
        val createBody = JSONObject().apply {
            put("type", "client-request")
            put("rpcId", UUID.randomUUID().toString())
            put("method", "session/create")
            put("payload", JSONObject().apply {
                put("args", JSONObject().apply {
                    put("request", JSONObject().apply {
                        put("sessionId", "trigger-${UUID.randomUUID().toString().substring(0, 8)}")
                        put("cwd", cwd)
                    })
                })
            })
        }
        val created = postJson(base, "/api/session/create", createBody, cookie) ?: return "agent_failed:session.create 无响应"
        val ok = created.optJSONObject("result")?.optBoolean("ok") ?: false
        if (!ok) {
            val err = created.optJSONObject("result")?.optJSONObject("error")
            return "agent_failed:session.create ${err?.optString("code")}: ${err?.optString("message")}"
        }
        val sessionId = created.optJSONObject("result")?.optJSONObject("value")?.optString("sessionId")
            ?: return "agent_failed:session.create 无 sessionId"
        val promptBody = JSONObject().apply {
            put("type", "client-request")
            put("rpcId", UUID.randomUUID().toString())
            put("method", "session/prompt")
            put("payload", JSONObject().apply {
                put("args", JSONObject().apply {
                    put("request", JSONObject().apply {
                        put("requestId", UUID.randomUUID().toString())
                        put("sessionId", sessionId)
                        put("mode", "queue")
                        put("content", org.json.JSONArray().put(JSONObject().put("type", "text").put("text", text)))
                    })
                })
            })
        }
        val prompted = postJson(base, "/api/session/prompt", promptBody, cookie) ?: return "agent_failed:session.prompt 无响应（会话 $sessionId 已建）"
        val pOk = prompted.optJSONObject("result")?.optBoolean("ok") ?: false
        return if (pOk) "started:$sessionId" else {
            val err = prompted.optJSONObject("result")?.optJSONObject("error")
            "agent_failed:session.prompt ${err?.optString("code")}: ${err?.optString("message")}"
        }
    }

    /**
     * 引擎 origin（authority 口径）：entryUrl 解析失败回落回环。
     * 与 cookie 铸取、POST 基址同源——cookie 授权方 = 请求 Host 头的 host:port，
     * 铸取与使用必须同 origin（t22：此前 POST 硬编码 127.0.0.1，LAN 模式下
     * authority 不匹配 → 401）。
     */
    private fun engineOrigin(port: Int): String = runCatching {
        val entryUrl = com.dsh.shell.EngineService.lastEntryUrl
            ?: return "http://127.0.0.1:$port"
        val u = URL(entryUrl)
        val host = u.host?.takeIf { it.isNotEmpty() } ?: "127.0.0.1"
        val p = if (u.port > 0) u.port else port
        // IPv6 字面量须带方括号（::1 → [::1]），否则 origin 非法
        val bracketed = if (host.contains(':')) "[$host]" else host
        "${u.protocol ?: "http"}://$bracketed:$p"
    }.getOrNull() ?: "http://127.0.0.1:$port"

    /**
     * 引擎认证 cookie：GET /connect?token=.. → 302 + Set-Cookie →
     * 返回 `name=value`（不含属性段）。entryUrl 取 EngineService.lastEntryUrl
     * （进程级缓存，listen 回调写入；引擎重启换新 token 时同步换新）。
     * 每次动作前重取：cookie 随引擎重启/过期失效，重取零成本且杜绝陈旧 cookie。
     *
     * t37：0.4.0-rc.1 引擎认证口径变更——旧 GET /?token=.. 铸出的是 v1 浏览器会话
     * cookie（deviceKind=browser），打 /api 一律 401；/connect 铸出 v2 API operator
     * cookie（authority 口径同请求 Host），PC 对设备引擎实测 /api/session/create 200。
     */
    private fun engineAuthCookie(port: Int, origin: String): String? = runCatching {
        val entryUrl = com.dsh.shell.EngineService.lastEntryUrl
            ?: return null
        val token = Regex("token=([^&]+)").find(entryUrl)?.groupValues?.get(1) ?: return null
        val conn = (URL("$origin/connect?token=$token").openConnection() as HttpURLConnection).apply {
            connectTimeout = AUTH_TIMEOUT_MS
            readTimeout = AUTH_TIMEOUT_MS
            requestMethod = "GET"
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
        }
        val code = conn.responseCode // 触发请求；任意状态行（含 303/401）均可读 cookie
        val cookie = conn.getHeaderField("Set-Cookie")?.substringBefore(';')?.trim().orEmpty()
        conn.disconnect()
        Log.i(TAG, "agent action: engine auth GET $origin -> HTTP $code, cookie=${if (cookie.isEmpty()) "none" else "ok"}")
        cookie.ifEmpty { null }
    }.getOrNull()

    private fun postJson(base: URL, endpoint: String, body: JSONObject, cookie: String? = null): JSONObject? = runCatching {
        val conn = (URL(base, endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            if (cookie != null) setRequestProperty("Cookie", cookie)
            outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        conn.disconnect()
        if (text.isEmpty()) null else org.json.JSONObject(text)
    }.getOrNull()
}
