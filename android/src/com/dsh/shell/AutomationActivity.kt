package com.dsh.shell

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.dsh.shell.trigger.ActionSpec
import com.dsh.shell.trigger.ConditionSpec
import com.dsh.shell.trigger.GeoPoint
import com.dsh.shell.trigger.RuleSpec
import com.dsh.shell.trigger.RuleSpecException
import com.dsh.shell.trigger.TriggerHub
import com.dsh.shell.trigger.TriggerKind
import com.dsh.shell.trigger.TriggerSpec
import org.json.JSONObject

/**
 * M4 FR-AUTO：自动化规则设置页（代码构建视图，与 PermissionActivity 同风格）。
 *
 * 规则列表：名称/触发/动作/最近执行 + 缺前置（定位/通知使用权）+ 降级提示（精确闹钟降级）。
 * 操作：新规则（表单对话框）/ 启用停用 / 删除 / 查看执行历史。
 * 真机入口：adb am start -n com.dsh.shell/.AutomationActivity
 */
class AutomationActivity : Activity() {
    private val TAG = "AutomationActivity"
    private lateinit var root: LinearLayout
    private lateinit var listHost: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AppContext.get() == null) AppContext.set(applicationContext)
        // t32-f1：UI 列表必须直读 DB——引擎未起时 TriggerHub 也得有 store，
        // 否则 rulesWithMeta() 恒空（DB 有行也不显示）。
        com.dsh.shell.trigger.TriggerHub.initIfNeeded(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(resources.getColor(android.R.color.white, theme))
            val pad = (48 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val title = TextView(this).apply {
            text = strKey("dsh_auto_title")
            textSize = 20f
            setPadding(0, 0, 0, 24)
        }
        val newRule = Button(this).apply {
            text = strKey("dsh_auto_new_rule")
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener { showCreateDialog(null) }
        }
        val refresh = Button(this).apply {
            text = strKey("dsh_auto_refresh")
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener { render() }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(newRule)
            addView(refresh)
        }
        val listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(listHost) }
        this.listHost = listHost
        root.addView(top)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
        ))
        setContentView(root)
        DshUi.applySystemBarInsets(root, topPadExtraDp = 12, bottomPadExtraDp = 16)
        root.requestApplyInsets()
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        listHost.removeAllViews()
        val views = TriggerHub.rulesWithMeta()
        if (views.isEmpty()) {
            listHost.addView(TextView(this).apply {
                text = strKey("dsh_auto_empty")
                setPadding(0, 12, 0, 12)
            })
            return
        }
        for (v in views) {
            listHost.addView(ruleRow(v))
        }
    }

    private fun ruleRow(v: TriggerHub.RuleView): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 16, 0, 16)
            val bottom = (16 * resources.displayMetrics.density).toInt()
            setPadding(0, bottom, 0, bottom)
            val line = View(this@AutomationActivity).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                setBackgroundColor(resources.getColor(android.R.color.darker_gray, theme))
            }
            addView(line)
        }
        val name = TextView(this).apply {
            text = (if (v.record.enabled) "● " else "○ ") + v.record.spec.name
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        row.addView(name)
        row.addView(TextView(this).apply {
            text = strKey("dsh_auto_lbl_trigger") + describeTrigger(v.record.spec.trigger) + "\n" +
                    strKey("dsh_auto_lbl_action") + describeAction(v.record.spec.action) + "\n" +
                    strKey("dsh_auto_lbl_last_run") + (v.lastRun?.outcome ?: strKey("dsh_auto_never"))
            textSize = 13f
        })
        if (v.missing.isNotEmpty() || v.caveats.isNotEmpty()) {
            row.addView(TextView(this).apply {
                text = buildString {
                    v.missing.forEach { append(strKey("dsh_auto_missing") + it + "\n") }
                    v.caveats.forEach { append(strKey("dsh_auto_caveat") + it + "\n") }
                }.trimEnd('\n')
                textSize = 12f
                setTextColor(resources.getColor(android.R.color.holo_red_dark, theme))
            })
        }
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(Button(this).apply {
            text = if (v.record.enabled) strKey("dsh_auto_disable") else strKey("dsh_auto_enable")
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener {
                TriggerHub.setEnabled(v.record.id, !v.record.enabled)
                render()
            }
        })
        buttons.addView(Button(this).apply {
            text = strKey("dsh_auto_edit")
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener { showCreateDialog(v.record.spec) }
        })
        buttons.addView(Button(this).apply {
            text = strKey("dsh_auto_history")
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener { showRunsDialog(v.record.id, v.record.spec.name) }
        })
        buttons.addView(Button(this).apply {
            text = strKey("dsh_auto_delete")
            minimumHeight = (48 * resources.displayMetrics.density).toInt()
            setOnClickListener {
                AlertDialog.Builder(this@AutomationActivity)
                    .setTitle(strKey("dsh_auto_delete_title"))
                    .setMessage(strKeyFmt("dsh_auto_delete_msg", v.record.spec.name))
                    .setPositiveButton(strKey("dsh_auto_delete")) { _, _ ->
                        TriggerHub.delete(v.record.id)
                        render()
                    }
                    .setNegativeButton(strKey("dsh_auto_cancel"), null)
                    .show()
            }
        })
        row.addView(buttons)
        return row
    }

    /** 新建/编辑表单（触发类型决定字段）。 */
    private fun showCreateDialog(existing: RuleSpec?) {
        val nameEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_name")
            setText(existing?.name ?: strKeyFmt("dsh_auto_default_rule_prefix", System.currentTimeMillis() / 1000))
        }
        val kindEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_kind")
            setText(existing?.trigger?.kind?.wire ?: "time")
        }
        val timeEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_time")
            setText(existing?.let { (it.trigger as TriggerSpec.Time).hhmm } ?: "08:00")
        }
        val daysEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_days")
            setText(existing?.let { (it.trigger as TriggerSpec.Time).days.joinToString(",") } ?: "1")
        }
        val everyEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_every")
            setText(existing?.let { (it.trigger as TriggerSpec.Time).everyMinutes?.toString() }.orEmpty())
        }
        val pkgEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_pkg")
            setText(existing?.let { (it.trigger as TriggerSpec.Notification).packageName }.orEmpty())
        }
        val keywordEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_keyword")
        }
        val latEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_lat")
            setText(existing?.let { (it.trigger as TriggerSpec.Geofence).point.lat.toString() } ?: "31.2304")
        }
        val lngEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_lng")
            setText(existing?.let { (it.trigger as TriggerSpec.Geofence).point.lng.toString() } ?: "121.4737")
        }
        val radiusEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_radius")
            setText(existing?.let { (it.trigger as TriggerSpec.Geofence).radiusM.toString() } ?: "200")
        }
        val promptEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_prompt")
            setText(existing?.let { (it.action as ActionSpec.Agent).prompt }.orEmpty())
            inputType = android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity = Gravity.TOP
            minLines = 3
        }
        val stepsEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_steps")
            setText(existing?.let { (it.action as ActionSpec.Steps).steps.joinToString(",") { it.tool } }.orEmpty())
        }
        val actionEt = EditText(this).apply {
            hint = strKey("dsh_auto_hint_action")
            setText(existing?.actionJson() ?: "agent")
        }

        val fields = listOf(nameEt, kindEt, timeEt, daysEt, everyEt, pkgEt, keywordEt, latEt, lngEt, radiusEt, promptEt, stepsEt, actionEt)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fields.forEach { et ->
                addView(et, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (12 * resources.displayMetrics.density).toInt() })
            }
        }
        AlertDialog.Builder(this)
            .setTitle(if (existing == null) strKey("dsh_auto_new_title") else strKey("dsh_auto_edit_title"))
            .setView(form)
            .setPositiveButton(strKey("dsh_auto_save")) { d, _ ->
                // t24：软键盘交互下按钮点击可能被吞（对话框先关、保存不落库）。
                // 先收键盘再保存，保存成功后显式 dismiss——保存不依赖对话框存活。
                hideIme(fields, currentFocus)
                runCatching { buildSpec(fields, existing == null) }
                    .onSuccess { spec ->
                        // t25：TriggerHub.create 内部 RuleValidation 抛 RuleSpecException 同样要接住，
                        // 否则校验失败会沿 AlertController$ButtonHandler 冒到 main 线程 → FATAL 崩溃。
                        runCatching {
                            if (existing == null) {
                                val id = TriggerHub.create(spec)
                                Log.i(TAG, "rule created id=$id")
                            } else {
                                // 编辑走 update：按名称回查 id（规则名唯一约定）。
                                val match = TriggerHub.rulesWithMeta()
                                    .firstOrNull { it.record.spec.name == existing.name }
                                if (match != null) {
                                    TriggerHub.update(match.record.id, spec, match.record.enabled)
                                    Log.i(TAG, "rule updated id=${match.record.id}")
                                } else {
                                    Log.e(TAG, "edit: rule not found by name")
                                }
                            }
                        }.onFailure { e ->
                            AlertDialog.Builder(this)
                                .setTitle(strKey("dsh_auto_invalid_title"))
                                .setMessage((e as? RuleSpecException)?.problems?.joinToString(strKey("dsh_auto_problem_sep")) ?: e.message ?: strKey("dsh_auto_unknown_error"))
                                .setPositiveButton(strKey("dsh_auto_got_it"), null)
                                .show()
                            return@onSuccess
                        }
                        // t32-f1：dismiss 后再重查渲染（对话框拆除与列表重建不互相吞点击）。
                        d.dismiss()
                        listHost.post { render() }
                    }
                    .onFailure { e ->
                        AlertDialog.Builder(this)
                            .setTitle(strKey("dsh_auto_invalid_title"))
                            .setMessage((e as? RuleSpecException)?.problems?.joinToString(strKey("dsh_auto_problem_sep")) ?: e.message ?: strKey("dsh_auto_unknown_error"))
                            .setPositiveButton(strKey("dsh_auto_got_it"), null)
                            .show()
                    }
            }
            .setNegativeButton(strKey("dsh_auto_cancel"), null)
            .show()
    }

    private fun buildSpec(fields: List<EditText>, isNew: Boolean): RuleSpec {
        val name = fields[0].text.toString().trim().ifEmpty { throw RuleSpecException(listOf(strKey("dsh_auto_err_name_empty"))) }
        val kind = fields[1].text.toString().trim().lowercase()
        val actionJson = fields[12].text.toString().trim().lowercase()
        val trigger = when (kind) {
            "time" -> {
                val hhmm = fields[2].text.toString().trim()
                val days = fields[3].text.toString().trim()
                    .split(",").mapNotNull { it.trim().toIntOrNull() }.sorted().distinct()
                val every = fields[4].text.toString().trim().toIntOrNull()
                TriggerSpec.Time(hhmm = hhmm, days = days, everyMinutes = every)
            }
            "notification" -> TriggerSpec.Notification(
                packageName = fields[5].text.toString().trim(),
                keyword = fields[6].text.toString().trim(),
            )
            "charging" -> TriggerSpec.Charging(plugged = true)
            "geofence" -> TriggerSpec.Geofence(
                point = GeoPoint(
                    fields[7].text.toString().trim().toDouble(),
                    fields[8].text.toString().trim().toDouble(),
                ),
                radiusM = fields[9].text.toString().trim().toFloat(),
            )
            else -> throw RuleSpecException(listOf(strKey("dsh_auto_err_kind")))
        }
        val action = if (actionJson == "steps") {
            val tools = fields[11].text.toString().trim()
                .split(",").map { it.trim() }.filter { it.isNotEmpty() }
            ActionSpec.Steps(steps = tools.map { com.dsh.shell.trigger.StepSpec(tool = it) })
        } else {
            ActionSpec.Agent(prompt = fields[10].text.toString().trim())
        }
        return RuleSpec(name, trigger, action = action)
    }

    private fun RuleSpec.actionJson(): String =
        if (action is ActionSpec.Steps) "steps" else "agent"

    /** t24：收起软键盘（clearFocus + hideSoftInputFromWindow）。保存路径先收键盘，
     *  避免 IME 交互下按钮点击被吞/对话框先关导致 spec 不落库。 */
    private fun hideIme(fields: List<EditText>, tokenView: View?) {
        fields.forEach { it.clearFocus() }
        val imm = getSystemService(InputMethodManager::class.java)
        if (imm != null && tokenView != null) {
            imm.hideSoftInputFromWindow(tokenView.windowToken, 0)
        }
    }

    private fun showRunsDialog(ruleId: Long, name: String) {
        val runs = TriggerHub.runs(ruleId)
        val text = if (runs.isEmpty()) strKey("dsh_auto_runs_empty") else runs.joinToString("\n") { r ->
            val time = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(r.firedAt))
            "$time  ${r.outcome}"
        }
        AlertDialog.Builder(this)
            .setTitle(strKeyFmt("dsh_auto_runs_title", name))
            .setMessage(text)
            .setPositiveButton(strKey("dsh_auto_close"), null)
            .show()
    }

    private fun dayName(day: Int): String = when (day) {
        1 -> strKey("dsh_auto_day1") ; 2 -> strKey("dsh_auto_day2") ; 3 -> strKey("dsh_auto_day3") ; 4 -> strKey("dsh_auto_day4")
        5 -> strKey("dsh_auto_day5") ; 6 -> strKey("dsh_auto_day6") ; 7 -> strKey("dsh_auto_day7") ; else -> "$day"
    }

    private fun describeTrigger(t: TriggerSpec): String = when (t) {
        is TriggerSpec.Time -> listOf(
            strKeyFmt("dsh_auto_trigger_time_head", t.hhmm, t.days.joinToString { dayName(it) }),
            t.everyMinutes?.let { strKeyFmt("dsh_auto_every_minutes", it) },
            strKey("dsh_auto_paren"),
        ).filterNotNull().joinToString("")
        is TriggerSpec.Notification -> strKeyFmt(
            "dsh_auto_notify", t.packageName,
            t.keyword?.let { strKey("dsh_auto_kwd_prefix") + it }.orEmpty(),
        )
        is TriggerSpec.Charging -> if (t.plugged) strKey("dsh_auto_plugged_in") else strKey("dsh_auto_plugged_out")
        is TriggerSpec.Geofence -> strKeyFmt("dsh_auto_geofence", t.point.lat, t.point.lng, t.radiusM)
    }

    private fun describeAction(a: ActionSpec): String = when (a) {
        is ActionSpec.Agent -> strKey("dsh_auto_agent") + a.prompt.take(40)
        is ActionSpec.Steps -> strKey("dsh_auto_steps") + a.steps.joinToString { it.tool }
    }

    companion object {
        /** 引擎内/深链入口。 */
        fun start(context: Context) {
            context.startActivity(Intent(context, AutomationActivity::class.java))
        }
    }
}
