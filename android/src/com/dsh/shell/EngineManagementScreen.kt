package com.dsh.shell

import android.app.Activity
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

/**
 * 引擎管理页（t71 重做，DSH-Android 原生风格）。
 *
 * 视觉口径同 SettingsActivity（DshUi.kt 组件库）：
 * - 底 #151517 / 卡 #2C2C2E 圆角 16 / 0.5dp #1FFFFFFF 描边 / 行文 #CFD3D6；
 * - 内容卡 + 弹窗统一 DshUi.darkDialog。
 *
 * t71 修复（t70 评审 findings）：
 * - F1（high）：状态卡此前只在进页时构建一次，引擎死亡/重启后一直是旧状态。
 *   现在 worker 轮询引擎 HTTP 端点（2s 超时），每次轮询原地刷新状态卡文本；
 *   MainActivity.handleServiceEvent 的 ACTION_DIED 分支调用 onEngineDied()，
 *   死亡即刻刷新（不等下一轮询）。
 * - F2（medium）：日志卡背景由 #1E1E20 改为代码卡口径 R16 #1B1B1C（DshUi.codeCard）。
 * - F3（low）：兼容清单删「技能中枢插件（Web GUI）」与「Системный 事件卡」两条噪声项。
 * - F4（low）：AlertDialog 弹窗统一换 darkDialog 口径。
 *
 * 页面 = MainActivity 引擎子页（EXTRA_SHOW_ENGINE_PAGE 直达），容器由 MainActivity 提供。
 */
class EngineManagementScreen(
    private val activity: Activity,
    private val container: LinearLayout,
    private val engineUrlOf: () -> String?,
) {
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "engine-mgmt").apply { isDaemon = true }
    }

    // t71 F1：状态卡与日志卡引用——轮询/死亡广播时原地刷新文本（不整页重建）。
    private var tvState: TextView? = null
    private var tvLog: TextView? = null
    // 轮询周期：引擎存活 2s；死亡后 30s 慢轮询省电（死亡路径有 onEngineDied 即时刷新）。
    private var lastEngineAlive = false

    // strKey/strKeyFmt 是 Context 扩展（Strings.kt）；本类非 Activity，补成员别名。
    private fun strKey(key: String): String = activity.strKey(key)
    private fun strKeyFmt(key: String, vararg args: Any?): String = activity.strKeyFmt(key, *args)

    fun build() {
        container.removeAllViews()
        val filesDir = activity.filesDir
        // 状态卡（t71 F1：tvState 引用保留，轮询原地刷新）。
        val stateCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, DshUi.dp(activity, 12), 0, DshUi.dp(activity, 12))
        }
        tvState = TextView(activity).apply {
            text = strKey("dsh_engine_mgmt_state_checking")
            setTextColor(DshUi.TEXT)
            textSize = 14f
        }
        stateCard.addView(tvState)
        container.addView(DshUi.card(activity, stateCard))

        // 日志卡（t71 F2：代码卡口径 R16 #1B1B1C）。
        val logCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, DshUi.dp(activity, 12), 0, DshUi.dp(activity, 12))
        }
        tvLog = TextView(activity).apply {
            text = strKey("dsh_engine_mgmt_no_log")
            setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.NORMAL)
            setTextColor(DshUi.TEXT2)
            textSize = 12f
        }
        logCard.addView(tvLog)
        container.addView(DshUi.codeCard(activity, logCard, strKey("dsh_engine_mgmt_log_banner")))

        // 操作按钮行（重启 Primary Md / 停止 Outline Md，右对齐）。
        container.addView(DshUi.buttonRow(
            activity,
            secondary = { stopEngine() },
            secondaryLabel = strKey("dsh_engine_mgmt_stop"),
            primary = { restartEngine() },
            primaryLabel = strKey("dsh_engine_mgmt_restart"),
        ))

        // 引擎目录解析（t39 口径：symlink/dir → 指针 → 扫描 .installed → null）。
        val engineInfo = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, DshUi.dp(activity, 12), 0, DshUi.dp(activity, 12))
        }
        engineInfo.addView(DshUi.bodyText(activity, resolveActiveEngineDir(filesDir)?.name
            ?: strKey("dsh_engine_mgmt_no_engine")))
        container.addView(DshUi.card(activity, engineInfo))

        // 兼容清单（t71 F3：删两条噪声项，保留有效三条）。
        container.addView(DshUi.sectionTitle(activity, strKey("dsh_engine_mgmt_compat")))
        val compatCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        for (item in compatList()) {
            compatCard.addView(compatRow(item))
        }
        container.addView(DshUi.card(activity, compatCard))

        // t71 F1：轮询启动（引擎端点探活 → 状态卡原地刷新）。
        startPolling()
    }

    /** t71 F1：引擎死亡回调（MainActivity.handleServiceEvent ACTION_DIED 分支调用）。 */
    fun onEngineDied() {
        lastEngineAlive = false
        activity.runOnUiThread {
            tvState?.text = strKey("dsh_engine_mgmt_state_dead")
        }
        refreshLog()
    }

    /** t71 F3：兼容清单（删「技能中枢插件（Web GUI）」与「Системный 事件卡」两条噪声项）。 */
    private fun compatList(): List<String> = listOf(
        strKey("dsh_engine_mgmt_compat_engine"),
        strKey("dsh_engine_mgmt_compat_webview"),
        strKey("dsh_engine_mgmt_compat_shizuku"),
    )

    private fun compatRow(item: String): LinearLayout {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = DshUi.dp(activity, 48)
            setPadding(0, DshUi.dp(activity, 8), 0, DshUi.dp(activity, 8))
        }
        row.addView(TextView(activity).apply {
            text = item
            setTextColor(DshUi.TEXT)
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(DshUi.stateDot(activity, true))
        return row
    }

    /** t71 F1：轮询引擎端点（GET /，2s 超时）→ 状态卡原地刷新。 */
    private fun startPolling() {
        worker.execute {
            while (true) {
                try {
                    Thread.sleep(if (lastEngineAlive) 2000L else 30_000L)
                } catch (_: InterruptedException) {
                    return@execute
                }
                val alive = probeEngine()
                lastEngineAlive = alive
                activity.runOnUiThread {
                    tvState?.text = if (alive) {
                        strKeyFmt("dsh_engine_mgmt_state_alive", engineUrlOf() ?: "—")
                    } else {
                        strKey("dsh_engine_mgmt_state_dead")
                    }
                }
                if (alive) refreshLog()
            }
        }
    }

    /** GET / 探活（2s 超时；引擎未起/不可达 → false）。 */
    private fun probeEngine(): Boolean {
        val url = engineUrlOf() ?: return false
        return runCatching {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 2000
            conn.readTimeout = 2000
            conn.requestMethod = "GET"
            conn.connect()
            val code = conn.responseCode
            conn.disconnect()
            code in 200..399
        }.getOrDefault(false)
    }

    /** 日志读取（filesDir/engine.log 尾部 64KB；失败回落空态文案）。 */
    private fun refreshLog() {
        worker.execute {
            val text = runCatching {
                val f = File(activity.filesDir, "engine.log")
                if (!f.exists()) "" else if (f.length() > 65_536) {
                    f.bufferedReader().use { r -> r.readText() }
                } else f.readText()
            }.getOrDefault("")
            activity.runOnUiThread {
                tvLog?.text = text.ifBlank { strKey("dsh_engine_mgmt_no_log") }
            }
        }
    }

    /** 停止引擎（stopService；下次启动经 EngineService 全量初始化路径拉起）。 */
    private fun stopEngine() {
        runCatching {
            activity.stopService(android.content.Intent(activity, EngineService::class.java))
        }
        activity.runOnUiThread {
            android.widget.Toast.makeText(
                activity, strKey("dsh_engine_mgmt_stopped"), android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }

    /** 重启引擎（与 MainActivity.restartEngine 同口径：stop+start 重走武装路径）。 */
    private fun restartEngine() {
        worker.execute {
            runCatching {
                activity.stopService(android.content.Intent(activity, EngineService::class.java))
                Thread.sleep(500)
                activity.startService(android.content.Intent(activity, EngineService::class.java))
            }
            activity.runOnUiThread {
                android.widget.Toast.makeText(
                    activity, strKey("dsh_engine_mgmt_restarting"), android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
}

/**
 * t39 门禁：按设备实际布局解析活动引擎目录（不再拼 engine/$sha 完整 sha 路径）。
 * 顺序：① files/engine 存在（真实目录或 symlink）→ 直用；
 * ② engine-current 指针 → engine-<sha16>/；③ 扫描 engine-* 带 .installed（跳过 staging）；④ null。
 */
internal fun resolveActiveEngineDir(filesDir: File): File? {
    val direct = File(filesDir, "engine")
    if (direct.isDirectory || java.nio.file.Files.isSymbolicLink(direct.toPath())) return direct
    val pointer = File(filesDir, EngineInstaller.ENGINE_CURRENT)
    val sha = pointer.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
    if (sha != null) {
        val byPointer = File(filesDir, "engine-$sha")
        if (byPointer.isDirectory) return byPointer
    }
    val candidates = filesDir.listFiles { f ->
        f.isDirectory && f.name.startsWith("engine-") && File(f, ".installed").exists()
    }?.sortedByDescending { it.name }
    candidates?.firstOrNull { it.name != "engine-staging" }?.let { return it }
    return null
}
