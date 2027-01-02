package com.dsh.shell

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.util.Log

/**
 * T109 权限页（PRD §6.5 FR-PERM-1/2/3，dev 冒烟口径，代码构建视图）。
 *
 * 数据源 = PermissionCatalog.all（15 项，D-11 起含开机自启开关）。每项：标题 + 用途说明 + 状态点
 * （已授予=绿 Done / 未授予=Idle）+ 右侧按钮（去授权 / 已授权 / 打开系统设置）；
 * 开机自启项右侧为 Switch（BootAccess 直读直写，FR-PERM-7）。
 *
 * FR-PERM-2：onResume 重算全部状态（resumeTick），从系统页返回即时刷新；
 * 挂起授权返回后自动继续（auto-continue 口径：返回即重查并记日志）。
 * FR-PERM-3：运行时权限被拒且 shouldShowRequestPermissionRationale=false
 * → permanentlyDenied，按钮变「打开系统设置」+ 底部受限设置提示。
 *
 * 机器可采口径（t36 冒烟）：每次交互 Log.i("PermissionPage", ...) 行——
 *   request <id> -> granted|denied|opened-settings|<detail>
 *   resume tick: <id>=<status>（14 项全量）
 *   auto-continue <id> -> granted|denied
 * 入口（FR-PERM-5 dev 口径）：adb am start -n com.dsh.shell/.PermissionActivity
 *   [--es item <id>]：带 item 即装载后自动对该项发起请求（逐项冒烟用）。
 */
class PermissionActivity : Activity() {
    companion object {
        private const val TAG = "PermissionPage"
        private const val EXTRA_ITEM = "item"
        private const val REQUEST_RUNTIME = 0x5E1
    }

    /** 根容器：lateinit——属性初始化器在 Activity attach 前执行（实测 NPE getResources()），
     *  必须在 onCreate 里创建。 */
    private lateinit var root: LinearLayout
    private val rows = mutableMapOf<String, RowViews>()
    private val permanentlyDenied = mutableSetOf<String>()
    /** 挂起授权项：从系统页返回后自动继续（FR-PERM-2）。 */
    private val pendingAutoContinue = mutableSetOf<String>()

    private data class RowViews(
        val dot: TextView,
        val statusText: TextView,
        val button: Button?,
        val toggle: android.widget.Switch?,
        val item: PermissionItem,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AppContext.get() == null) AppContext.set(applicationContext)
        title = strKey("dsh_perm_page_title")
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        for (item in PermissionCatalog.all) {
            root.addView(buildRow(item))
        }
        hintView = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFB26A00.toInt())
            setPadding(0, 24, 0, 0)
            visibility = android.view.View.GONE
        }
        root.addView(hintView)
        val scroll = android.widget.ScrollView(this).apply {
            clipToPadding = false
            addView(root)
        }
        setContentView(scroll)
        DshUi.applySystemBarInsets(scroll, topPadExtraDp = 12, bottomPadExtraDp = 16)
        scroll.requestApplyInsets()
        Log.i(TAG, "page loaded: ${PermissionCatalog.all.size} items")
        intent.getStringExtra(EXTRA_ITEM)?.let { requestedId = it }
    }

    private lateinit var hintView: TextView
    private var requestedId: String? = null

    private fun buildRow(item: PermissionItem): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 24, 0, 24)
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            textSize = 16f
            text = item.displayTitle(this@PermissionActivity)
        })
        textCol.addView(TextView(this).apply {
            textSize = 13f
            setTextColor(0xFF9E9E9E.toInt())
            text = item.displayPurpose(this@PermissionActivity)
        })
        val dot = TextView(this).apply {
            textSize = 12f
            text = "Idle"
            setPadding(0, 0, 12, 0)
        }
        val statusText = TextView(this).apply {
            textSize = 12f
            setPadding(0, 0, 12, 0)
        }
        // FR-PERM-7（D-11）：开机自启项渲染为开关（用户设置项），不是授权按钮。
        val toggle: android.widget.Switch? = if (item.kind == PermissionKind.TOGGLE) {
            android.widget.Switch(this).apply {
                textSize = 13f
                // t22 a11y：开关无文字，TalkBack 播报它控制的权限项标题。
                contentDescription = item.displayTitle(this@PermissionActivity)
                setOnCheckedChangeListener { _, checked ->
                    BootAccess.setEnabled(this@PermissionActivity, checked)
                    Log.i(TAG, "toggle ${item.id} -> ${if (checked) "on" else "off"}")
                    renderRow(item, statusOf(item))
                }
            }
        } else null
        val button = Button(this).apply {
            textSize = 13f
            setOnClickListener { onAuthorizeClicked(item) }
        }
        row.addView(textCol)
        row.addView(dot)
        row.addView(statusText)
        if (toggle != null) row.addView(toggle) else row.addView(button)
        rows[item.id] = RowViews(dot, statusText, if (item.kind == PermissionKind.TOGGLE) null else button, toggle, item)
        return row
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_ITEM)?.let { id ->
            val item = PermissionCatalog.byId(id)
            if (item != null) {
                Log.i(TAG, "request $id -> auto-request on new intent")
                onAuthorizeClicked(item)
            } else {
                Log.e(TAG, "unknown item id: $id")
            }
        }
        refreshAll()
    }

    override fun onResume() {
        super.onResume()
        // FR-PERM-2：每次 onResume 重算状态（resumeTick）。
        val statuses = refreshAll()
        Log.i(TAG, "resume tick: ${statuses.entries.joinToString { "${it.key}=${it.value}" }}")
        // 挂起授权自动继续：从系统页返回且状态已变 → 记 auto-continue 结果。
        for (id in pendingAutoContinue.toList()) {
            val item = PermissionCatalog.byId(id) ?: continue
            val now = statusOf(item)
            Log.i(TAG, "auto-continue $id -> $now")
            if (now == "granted") permanentlyDenied.remove(id)
        }
        pendingAutoContinue.clear()
        // 任意投递路径取 item：onCreate 设的 requestedId，或当前 intent 的 extra
        // （任务恢复/普通投递时 onCreate 不重跑，requestedId 为空——实测 07:43 恢复实例
        // 丢 extra 的口径）。
        val id = requestedId ?: intent.getStringExtra(EXTRA_ITEM)
        requestedId = null
        id?.let { id ->
            val item = PermissionCatalog.byId(id) ?: run {
                Log.e(TAG, "unknown item id: $id")
                return@let
            }
            Log.i(TAG, "request $id -> auto-request on load")
            onAuthorizeClicked(item)
        }
    }

    /** 14 项全量重算；返回 id->status 映射（机器口径）。 */
    private fun refreshAll(): Map<String, String> {
        val out = mutableMapOf<String, String>()
        for (item in PermissionCatalog.all) {
            val status = statusOf(item)
            out[item.id] = status
            renderRow(item, status)
        }
        updateHint()
        return out
    }

    private fun statusOf(item: PermissionItem): String {
        return when (item.kind) {
            PermissionKind.ALWAYS_GRANTED -> "granted"
            // FR-PERM-7（D-11）：开机自启 = 用户设置项，状态直读 BootAccess（默认关）。
            PermissionKind.TOGGLE ->
                if (BootAccess.isEnabled(this)) "granted" else "idle"
            PermissionKind.RUNTIME -> {
                val granted = item.runtimePermissions.all {
                    checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
                }
                if (granted) "granted" else "idle"
            }
            PermissionKind.SETTINGS -> {
                if (!item.checkable) return "idle" // 无 API 可查：dev 口径恒 Idle（去授权跳系统页）
                when (item.id) {
                    "battery" -> {
                        val pm = getSystemService(PowerManager::class.java)
                        if (pm.isIgnoringBatteryOptimizations(packageName)) "granted" else "idle"
                    }
                    "exact_alarm" -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val am = getSystemService(android.app.AlarmManager::class.java)
                            if (am.canScheduleExactAlarms()) "granted" else "idle"
                        } else "granted"
                    }
                    "overlay" -> if (Settings.canDrawOverlays(this)) "granted" else "idle"
                    "files" -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                            android.os.Environment.isExternalStorageManager()
                        ) "granted" else "idle"
                    }
                    "write_settings" -> if (Settings.System.canWrite(this)) "granted" else "idle"
                    "accessibility" -> {
                        val svc = Settings.Secure.getString(contentResolver, "enabled_accessibility_services")
                        if (PermissionMatch.isComponentEnabled(svc, packageName, "com.dsh.shell.DshAccessibilityService")) "granted" else "idle"
                    }
                    "notif_access" -> {
                        val nl = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
                        if (PermissionMatch.isComponentEnabled(nl, packageName, "com.dsh.shell.DshNotificationListener")) "granted" else "idle"
                    }
                    else -> "idle"
                }
            }
        }
    }

    private fun renderRow(item: PermissionItem, status: String) {
        val v = rows[item.id] ?: return
        val granted = status == "granted"
        v.dot.text = if (granted) "Done" else "Idle"
        v.dot.setTextColor(if (granted) 0xFF138A4A.toInt() else 0xFFB0B0B0.toInt())
        v.statusText.text = if (granted) "已授予" else "未授予"
        v.statusText.text = if (granted) strKey("dsh_perm_status_granted") else strKey("dsh_perm_status_not_granted")
        // FR-PERM-7（D-11）：开关项不渲染按钮文案，直接同步 Switch 状态。
        v.toggle?.let {
            it.isEnabled = true
            it.isChecked = granted
            return
        }
        v.button?.text = when {
            granted -> strKey("dsh_perm_btn_authorized")
            permanentlyDenied.contains(item.id) -> strKey("dsh_perm_btn_open_settings")
            else -> strKey("dsh_perm_btn_authorize")
        }
        v.button?.isEnabled = !granted
    }

    private fun onAuthorizeClicked(item: PermissionItem) {
        when (item.kind) {
            PermissionKind.RUNTIME -> requestRuntime(item)
            PermissionKind.SETTINGS -> openSettingsPage(item)
            PermissionKind.ALWAYS_GRANTED -> Log.i(TAG, "request ${item.id} -> always granted (install-time)")
            // FR-PERM-7（D-11）：开关项由 Switch 自己的监听器处理，这里不响应。
            PermissionKind.TOGGLE -> Log.i(TAG, "request ${item.id} -> toggle (handled by switch)")
        }
    }

    private fun requestRuntime(item: PermissionItem) {
        Log.i(TAG, "request ${item.id} -> runtime dialog (${item.runtimePermissions.joinToString { it.substring(it.lastIndexOf('.') + 1) }})")
        requestPermissions(item.runtimePermissions, REQUEST_RUNTIME.toRequestCode(item))
    }

    private fun openSettingsPage(item: PermissionItem) {
        val intent = Intent(item.settingsAction).apply {
            item.settingsData?.let { data = it }
        }
        Log.i(TAG, "request ${item.id} -> opened-settings (${item.settingsAction?.substringAfterLast('.')})")
        pendingAutoContinue.add(item.id)
        startActivity(intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        val item = PermissionCatalog.all.getOrNull(requestCode - REQUEST_RUNTIME) ?: return
        val denied = permissions.withIndex()
            .filter { grantResults[it.index] != PackageManager.PERMISSION_GRANTED }
            .map { it.value }
        if (denied.isEmpty()) {
            Log.i(TAG, "request ${item.id} -> granted")
            return
        }
        // FR-PERM-3：不再询问判定（shouldShowRequestPermissionRationale=false 且已拒绝过）。
        val rationale = shouldShowRequestPermissionRationale(permissions.first())
        if (!rationale) {
            permanentlyDenied.add(item.id)
            Log.i(TAG, "request ${item.id} -> permanently-denied (${denied.joinToString { it.substringAfterLast('.') }})")
        } else {
            Log.i(TAG, "request ${item.id} -> denied (${denied.joinToString { it.substringAfterLast('.') }})")
        }
    }

    private fun updateHint() {
        if (permanentlyDenied.isEmpty()) {
            hintView.visibility = android.view.View.GONE
            return
        }
        hintView.visibility = android.view.View.VISIBLE
        hintView.text = strKeyFmt("dsh_perm_hint_restricted", permanentlyDenied.joinToString { it })
    }

    private fun Int.toRequestCode(item: PermissionItem): Int = REQUEST_RUNTIME + PermissionCatalog.all.indexOf(item)
}
