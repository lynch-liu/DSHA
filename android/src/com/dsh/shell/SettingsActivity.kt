package com.dsh.shell

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import com.dsh.shell.trigger.RuleStore
import java.io.File
import java.util.concurrent.Executors

/**
 * 壳 UI 2.1（t71）：设置页按 DSH-Android 原生风格复刻重做。
 *
 * 视觉口径（与 DSH-Android「手机权限」页同款原生风格）：
 * - 底 #151517 / 卡 #2C2C2E 圆角 16 / 0.5dp #1FFFFFFF 描边 / 行文 #CFD3D6 / 标题 #F9FAFB；
 * - 首页 = 分组卡片索引（矢量图标位 + 标题 + 一行说明 + 右侧箭头 chevron_right）；
 * - 子页 = 页标题 + 返回（Outline + chevron_left）+ 内容卡；
 * - 开关统一自绘 DshSwitch（蓝 #7AAAFF 开 / 灰 #43454A 关），状态用 StateDot（绿/灰）；
 * - 弹窗统一 darkDialog（R28 #2C2C2E + #33FFFFFF 描边）。
 *
 * 六组：① 权限 ② 手机能力（五组开关，接 CapabilityStore）③ Shizuku·ADB ④ 引擎 ⑤ 自动化
 * ⑥ 诊断；「手机能力」同层挂 App 经验记忆子页（AppNotesStore 原子落盘，与 /app-notes 同文件）。
 *
 * 口径：纯代码构建 UI（无 res/layout），组件全部经 UiKit.kt；触控目标 ≥48dp，
 * 开关 contentDescription=行标签。入口契约不变：dshdroid://settings 深链落本页；
 * 引擎/自检入口经 MainActivity extra（EXTRA_SHOW_ENGINE_PAGE / EXTRA_SHOW_DOCTOR）跨页跳转。
 */
class SettingsActivity : Activity() {
    private val TAG = "SettingsActivity"
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "settings-page").apply { isDaemon = true }
    }

    // 子页未打开前为 null：onResume 的刷新必须空安全（未进子页不能碰未初始化视图）。
    private var tvShizuku: android.widget.TextView? = null
    private var tvShizukuHint: android.widget.TextView? = null
    private var tvLanHost: android.widget.TextView? = null
    private var tvPermissionSummary: android.widget.TextView? = null
    private var tvAutomationRules: android.widget.TextView? = null

    // t4：当前页标识（"index"/"permissions"/…）——授权从系统页返回后按此重进当前页，
    // 重建行状态（此前行只在进页时构建一次，授权返回后一直显示旧状态）。
    private var currentPage: String? = null
    // t4：内容根引用（onCreate 创建；onResume/onActivityResult 重建当前页用）。
    private var contentRoot: LinearLayout? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // t22：本页 exported=true，adb/深链可冷启动直达——此前 AppContext 仅
        // EngineService 注入，未先开 MainActivity 时顶层构建件取不到 app context
        // → ru-RU 等任何语言冷启动均崩。Application 级兜底注入：set 只写一次。
        if (AppContext.get() == null) AppContext.set(applicationContext)
        val scroll = ScrollView(this)
        val root = DshUi.page(this)
        scroll.addView(root)
        setContentView(scroll)
        contentRoot = root
        // 系统栏 inset 统一留白（状态栏 + 手势条），内容不压栏。
        scroll.clipToPadding = false
        DshUi.applySystemBarInsets(scroll, topPadExtraDp = 12, bottomPadExtraDp = 16)
        scroll.requestApplyInsets()
        showIndex(root)
        // UX-BACK-1：设置子页内系统返回回到设置首页，首页再返回退出设置页。
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
        ) {
            val r = contentRoot
            if (currentPage != null && currentPage != "index" && r != null) {
                showIndex(r)
            } else {
                finish()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // t4：权限页（含 SETTINGS 授权行）与各子页此前只在进页时构建一次，
        // 授权从系统页返回后状态不刷新——回页按 currentPage 重进当前页重建行状态。
        val page = currentPage
        if (page != null) {
            val root = contentRoot ?: return
            when (page) {
                "permissions" -> showPermissionsPage(root)
                "capability" -> showCapabilityPage(root)
                "app_notes" -> showAppNotesPage(root)
                "shizuku" -> showShizukuPage(root)
                "engine" -> showEnginePage(root)
                "automation" -> showAutomationPage(root)
                "diagnostics" -> showDiagnosticsPage(root)
                else -> showIndex(root)
            }
        }
        // 回页重算：权限状态 / Shizuku 通道可能从系统页变更回来。
        refreshShizuku()
        refreshPermissionSummary()
        refreshAutomationSummary()
        tvLanHost?.text = strKey("dsh_settings_lan_state") + ": " +
            (if (LanAccess.isEnabled(this)) strKeyFmt("dsh_settings_lan_on", LanAccess.getHost(this)) else strKey("dsh_settings_lan_off"))
    }

    // ---- 首页：分组卡片索引（矢量图标 + 标题 + 说明 + chevron_right） ----

    private fun showIndex(root: LinearLayout) {
        currentPage = "index"
        root.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(DshUi.dp(this@SettingsActivity, 16), DshUi.dp(this@SettingsActivity, 8), DshUi.dp(this@SettingsActivity, 16), DshUi.dp(this@SettingsActivity, 8))
            addView(DshUi.pageTitle(this@SettingsActivity, strKey("dsh_settings_title")))
            addView(DshUi.caption(this@SettingsActivity, strKey("dsh_settings_subtitle")))
        }
        root.addView(header)

        root.addView(DshUi.iconRow(this, "ic_dsh_shield", strKey("dsh_settings_group_permissions"), onClick = {
            showPermissionsPage(root)
        }))
        root.addView(DshUi.iconRow(this, "ic_dsh_phone_android", strKey("dsh_settings_group_capabilities"), onClick = {
            showCapabilityPage(root)
        }))
        root.addView(DshUi.iconRow(this, "ic_dsh_terminal", strKey("dsh_settings_group_shizuku"), onClick = {
            showShizukuPage(root)
        }))
        root.addView(DshUi.iconRow(this, "ic_dsh_gauge", strKey("dsh_settings_group_engine"), onClick = {
            showEnginePage(root)
        }))
        root.addView(DshUi.iconRow(this, "ic_dsh_automation", strKey("dsh_settings_group_automation"), onClick = {
            showAutomationPage(root)
        }))
        root.addView(DshUi.iconRow(this, "ic_dsh_doctor", strKey("dsh_settings_group_diagnostics"), onClick = {
            showDiagnosticsPage(root)
        }))
        // App 经验记忆入口（DSH-Android「能力」页同层级的记忆管理）。
        root.addView(DshUi.iconRow(this, "ic_dsh_edit", strKey("dsh_settings_apps_notes_title"), onClick = {
            showAppNotesPage(root)
        }))
    }

    // ---- 子页通用骨架 ----

    private fun showSubPage(root: LinearLayout, page: String, titleRes: String, build: LinearLayout.() -> Unit) {
        currentPage = page
        root.removeAllViews()
        val padH = DshUi.dp(this, 16)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, DshUi.dp(this@SettingsActivity, 8), padH, DshUi.dp(this@SettingsActivity, 4))
            addView(DshUi.pageTitle(this@SettingsActivity, strKey(titleRes)))
            // 返回行：Outline 按钮 + chevron_left（DSH-Android 子页顶栏口径）。
            // 注意：root 是竖排 LinearLayout，button() 默认 LayoutParams(0,WRAP_CONTENT,1f)
            // 在竖排父容器里宽度为 0——必须显式改 WRAP_CONTENT，否则按钮隐形不可点。
            addView(DshUi.button(this@SettingsActivity, strKey("dsh_settings_back_arrow"), DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.MD) {
                showIndex(root)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = DshUi.dp(this@SettingsActivity, 8) }
                compoundDrawablePadding = DshUi.dp(this@SettingsActivity, 4)
                setCompoundDrawablesRelativeWithIntrinsicBounds(
                    resources.getIdentifier("ic_dsh_chevron_left", "drawable", packageName), 0, 0, 0,
                )
            })
        }
        root.addView(header)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = DshUi.dp(this@SettingsActivity, 12) }
        }
        content.build()
        root.addView(DshUi.card(this, content))
    }

    // ---- ① 权限（StateDot 状态行 + 自绘开关/授权按钮） ----

    private fun showPermissionsPage(root: LinearLayout) {
        showSubPage(root, "permissions", "dsh_settings_group_permissions") {
            // 汇总行：状态点 + 已授权计数。
            addView(permissionSummaryRow())
            for (item in PermissionCatalog.all) {
                permissionRow(this, item)
            }
            DshUi.buttonRow(
                this@SettingsActivity,
                secondary = { startActivity(Intent(this@SettingsActivity, PermissionActivity::class.java)) },
                secondaryLabel = strKey("dsh_settings_full_perm_page"),
            )
        }
        refreshPermissionSummary()
    }

    /** 汇总行：绿点 + 「运行时权限 x/y 已授权」。 */
    private fun permissionSummaryRow(): LinearLayout {
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, DshUi.dp(this@SettingsActivity, 10), 0, DshUi.dp(this@SettingsActivity, 10))
        }
        holder.addView(DshUi.stateDot(this, true))
        holder.addView(android.widget.TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(DshUi.dp(this@SettingsActivity, 10), 0, 0, 0)
        })
        tvPermissionSummary = android.widget.TextView(this).apply {
            text = strKeyFmt("dsh_settings_perm_summary", 0, 0)
            setTextColor(DshUi.TEXT2)
            textSize = 14f
        }
        holder.addView(tvPermissionSummary)
        return holder
    }

    /** 权限行：左标题+说明，右侧已授权=绿点+文字、开关项=自绘开关、否则 Outline 授权按钮。 */
    private fun permissionRow(parent: LinearLayout, item: PermissionItem) {
        val status = statusOf(item)
        val granted = status == "granted"
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = DshUi.dp(this@SettingsActivity, 48)
            setPadding(0, DshUi.dp(this@SettingsActivity, 8), 0, DshUi.dp(this@SettingsActivity, 8))
        }
        val title = android.widget.TextView(this).apply {
            text = item.displayTitle(this@SettingsActivity)
            setTextColor(DshUi.TEXT)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val purpose = android.widget.TextView(this).apply {
            text = item.displayPurpose(this@SettingsActivity)
            setTextColor(DshUi.TEXT3)
            textSize = 12f
            setPadding(0, DshUi.dp(this@SettingsActivity, 2), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(title)
        textCol.addView(purpose)
        holder.addView(textCol)
        when {
            item.kind == PermissionKind.TOGGLE -> {
                // 开机自启：状态 = 自启组件注册态（BootAccess，SP + 组件注册双写）。
                holder.addView(DshUi.dshSwitch(this, item.displayTitle(this@SettingsActivity)).apply {
                    setChecked(BootAccess.isEnabled(this@SettingsActivity), false)
                    setOnCheckedChangeListener { checked ->
                        BootAccess.setEnabled(this@SettingsActivity, checked)
                        toast(strKey(if (checked) "dsh_settings_boot_on_toast" else "dsh_settings_boot_off_toast"))
                    }
                })
            }
            granted -> {
                val state = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                state.addView(DshUi.stateDot(this, true))
                state.addView(android.widget.TextView(this).apply {
                    text = strKey("dsh_settings_granted")
                    setTextColor(DshUi.OK)
                    textSize = 13f
                    setPadding(DshUi.dp(this@SettingsActivity, 6), 0, 0, 0)
                })
                holder.addView(state)
            }
            else -> {
                holder.addView(DshUi.button(
                    this, strKey("dsh_settings_authorize"), DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.SM,
                ) { onAuthorize(item) })
            }
        }
        parent.addView(holder)
    }

    private fun onAuthorize(item: PermissionItem) {
        when (item.kind) {
            PermissionKind.RUNTIME -> requestPermissions(
                item.runtimePermissions, REQUEST_RUNTIME + PermissionCatalog.all.indexOf(item),
            )
            PermissionKind.SETTINGS -> {
                // t4：经 startActivityForResult 发出——onActivityResult 回页后
                // 按 currentPage 重进当前页重建行状态（SETTINGS 授权返回必刷新）。
                val intent = Intent(item.settingsAction).apply {
                    item.settingsData?.let { data = it }
                }
                startActivityForResult(intent, REQ_SETTINGS)
            }
            PermissionKind.ALWAYS_GRANTED -> Unit
            PermissionKind.TOGGLE -> Unit // 开关项由开关自身监听器处理
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissionSummary()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SETTINGS) {
            // t4：授权从系统页返回后按当前页重建（行状态此前只在进页时构建一次）。
            val page = currentPage
            val root = contentRoot ?: return
            when (page) {
                "permissions" -> showPermissionsPage(root)
                "capability" -> showCapabilityPage(root)
                "app_notes" -> showAppNotesPage(root)
                "shizuku" -> showShizukuPage(root)
                "engine" -> showEnginePage(root)
                "automation" -> showAutomationPage(root)
                "diagnostics" -> showDiagnosticsPage(root)
                else -> showIndex(root)
            }
        }
    }

    private fun refreshPermissionSummary() {
        val runtimeIds = PermissionCatalog.all
            .filter { it.kind == PermissionKind.RUNTIME }
            .flatMap { it.runtimePermissions.asList() }
            .distinct()
        val granted = runtimeIds.count {
            runCatching { checkSelfPermission(it) }.getOrDefault(
                android.content.pm.PackageManager.PERMISSION_DENIED,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        tvPermissionSummary?.text = strKeyFmt("dsh_settings_perm_summary", granted, runtimeIds.size)
    }

    /** t19：自动化区摘要（已启用规则数；RuleStore 读失败回落 0，不阻塞页面）。 */
    private fun refreshAutomationSummary() {
        val enabled = runCatching { RuleStore(this).all().count { it.enabled } }.getOrDefault(0)
        tvAutomationRules?.text = strKeyFmt("dsh_settings_automation_count", enabled)
    }

    /** 与 PermissionActivity.statusOf 同口径（三态判定）。 */
    private fun statusOf(item: PermissionItem): String {
        return when (item.kind) {
            PermissionKind.ALWAYS_GRANTED -> "granted"
            PermissionKind.TOGGLE ->
                if (BootAccess.isEnabled(this)) "granted" else "idle"
            PermissionKind.RUNTIME -> {
                val granted = item.runtimePermissions.all {
                    checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED
                }
                if (granted) "granted" else "idle"
            }
            PermissionKind.SETTINGS -> {
                if (!item.checkable) return "idle"
                when (item.id) {
                    "battery" -> {
                        val pm = getSystemService(PowerManager::class.java)
                        if (pm?.isIgnoringBatteryOptimizations(packageName) == true) "granted" else "idle"
                    }
                    "exact_alarm" -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val am = getSystemService(android.app.AlarmManager::class.java)
                            if (am?.canScheduleExactAlarms() == true) "granted" else "idle"
                        } else "granted"
                    }
                    "overlay" -> if (Settings.canDrawOverlays(this)) "granted" else "idle"
                    // t4 回读口径（此前落 idle，授权后一直显示未授权）：
                    "files" -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                            Environment.isExternalStorageManager()
                        ) "granted" else "idle"
                    }
                    "accessibility" -> {
                        val svc = Settings.Secure.getString(contentResolver, "enabled_accessibility_services")
                        if (svc?.contains(COMPONENT_ACCESSIBILITY) == true) "granted" else "idle"
                    }
                    "notif_access" -> {
                        val nl = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
                        if (nl?.contains(COMPONENT_NOTIF_LISTENER) == true) "granted" else "idle"
                    }
                    else -> "idle"
                }
            }
        }
    }

    // ---- ② 手机能力（五组开关，接 CapabilityStore，英文 i18n 键） ----

    private fun showCapabilityPage(root: LinearLayout) {
        showSubPage(root, "capability", "dsh_settings_group_capabilities") {
            for (group in CapabilityStore.GROUP_ORDER) {
                val label = capabilityLabel(group)
                val hint = capabilityHint(group)
                addView(DshUi.sectionTitle(this@SettingsActivity, label))
                addView(DshUi.caption(this@SettingsActivity, hint))
                val enabled = CapabilityStore.isEnabled(this@SettingsActivity, group)
                val sw = DshUi.dshSwitch(
                    this@SettingsActivity,
                    // 无障碍：开关播报它控制什么（组名+门禁说明）。
                    strKeyFmt("dsh_settings_capability_switch_desc", label),
                )
                addView(sw)
                sw.setOnCheckedChangeListener { on ->
                    // 设置页开关即时落盘（SP apply 异步），门禁下次 dispatch 即读到。
                    CapabilityStore.setEnabled(this@SettingsActivity, group, on)
                    toast(if (on) strKey("dsh_settings_cap_gate_on") else strKey("dsh_settings_cap_gate_off"))
                }
                sw.setChecked(enabled, false)
                addView(DshUi.caption(this@SettingsActivity, strKey("dsh_settings_cap_gate_note_desc")).apply {
                    setPadding(0, DshUi.dp(this@SettingsActivity, 2), 0, DshUi.dp(this@SettingsActivity, 10))
                })
            }
        }
    }

    /** 五组展示名/说明走英文 i18n 键（t71：不再硬编码中文 GROUP_DISPLAY/GROUP_HINT）。 */
    private fun capabilityLabel(group: String): String = when (group) {
        "files" -> strKey("dsh_settings_cap_group_files")
        "apps" -> strKey("dsh_settings_cap_group_apps")
        "screen" -> strKey("dsh_settings_cap_group_screen")
        "system" -> strKey("dsh_settings_cap_group_system")
        "notifications" -> strKey("dsh_settings_cap_group_notifications")
        else -> group
    }

    private fun capabilityHint(group: String): String = when (group) {
        "files" -> strKey("dsh_settings_cap_group_files_hint")
        "apps" -> strKey("dsh_settings_cap_group_apps_hint")
        "screen" -> strKey("dsh_settings_cap_group_screen_hint")
        "system" -> strKey("dsh_settings_cap_group_system_hint")
        "notifications" -> strKey("dsh_settings_cap_group_notifications_hint")
        else -> ""
    }

    // ---- App 经验记忆（App 列表 + 每包笔记，AppNotesStore） ----

    private fun showAppNotesPage(root: LinearLayout) {
        showSubPage(root, "app_notes", "dsh_settings_apps_notes_title") {
            DshUi.buttonRow(
                this@SettingsActivity,
                secondary = { showAppNotesPage(root) },
                secondaryLabel = strKey("dsh_settings_apps_refresh"),
            )
            val list = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            addView(list)
            worker.execute {
                val apps = runCatching { listLaunchableApps() }.getOrDefault(emptyList())
                // t70：getNote(pkg) 返回该包当前 text（绝不再返回整条 JSON）。
                val texts = apps.associate { app ->
                    app.packageName to runCatching {
                        AppNotesStore.getNote(this@SettingsActivity, app.packageName)
                    }.getOrNull()
                }
                postUi {
                    if (apps.isEmpty()) {
                        list.addView(DshUi.caption(this@SettingsActivity, strKey("dsh_settings_apps_notes_empty")))
                    }
                    for (app in apps) {
                        list.addView(appNoteRow(app, texts[app.packageName].orEmpty()))
                    }
                }
            }
        }
    }

    /** 一行 App：label + 包名 + 当前笔记摘要；点按弹 darkDialog 编辑（保存原子落盘）。 */
    private fun appNoteRow(app: AppInfo, currentNote: String): LinearLayout {
        val ctx = this
        val holder = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, DshUi.dp(ctx, 10), 0, DshUi.dp(ctx, 10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        holder.addView(android.widget.TextView(ctx).apply {
            text = "${app.label}（${app.packageName}）"
            setTextColor(DshUi.TEXT)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        val noteView = android.widget.TextView(ctx).apply {
            text = currentNote.ifBlank { strKey("dsh_settings_apps_note_never") }
            setTextColor(DshUi.TEXT3)
            textSize = 12f
            setPadding(0, DshUi.dp(ctx, 2), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        holder.addView(noteView)
        holder.setOnClickListener {
            val edit = EditText(ctx).apply {
                setText(currentNote)
                hint = strKey("dsh_settings_apps_note_hint")
                setTextColor(DshUi.TEXT)
                setSingleLine(false)
                setLines(4)
                setBackgroundColor(DshUi.INPUT)
                setPadding(DshUi.dp(ctx, 12), DshUi.dp(ctx, 8), DshUi.dp(ctx, 12), DshUi.dp(ctx, 8))
            }
            DshUi.darkDialog(
                ctx, strKeyFmt("dsh_settings_apps_note_edit_title", app.label), { content ->
                content.addView(edit)
            }, listOf(
                DshUi.BtnVariant.OUTLINE to (strKey("dsh_settings_cancel") to {}),
                DshUi.BtnVariant.PRIMARY to (strKey("dsh_settings_apps_note_save") to {
                    val text = edit.text.toString().trim()
                    // t70：单条合并保存（putNoteForPkg）——只动该包条目，其余应用原样保留。
                    when (val r = AppNotesStore.putNoteForPkg(this@SettingsActivity, app.packageName, text)) {
                        is AppNotesStore.PutOutcome.Saved -> {
                            toast(strKey("dsh_settings_apps_note_saved"))
                            noteView.text = text.ifBlank { strKey("dsh_settings_apps_note_never") }
                        }
                        is AppNotesStore.PutOutcome.Duplicate -> toast(
                            strKeyFmt("dsh_settings_apps_note_duplicate", r.note.text),
                        )
                        is AppNotesStore.PutOutcome.Rejected -> toast(r.message)
                        is AppNotesStore.PutOutcome.NotFound -> toast(r.id)
                    }
                }),
            )).also { it.setOnDismissListener(null) }
        }
        return holder
    }

    /** 启动器应用列表（label + 包名；PackageManager 口径）。 */
    private data class AppInfo(val packageName: String, val label: String)

    private fun listLaunchableApps(): List<AppInfo> {
        val out = ArrayList<AppInfo>()
        val pm = packageManager
        runCatching {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(launcherIntent, 0)
            for (ri in apps) {
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrNull() ?: ri.activityInfo.name
                out.add(AppInfo(ri.activityInfo.packageName, label))
            }
        }
        out.sortBy { it.label }
        return out.distinctBy { it.packageName }
    }

    // ---- ③ Shizuku·ADB（授权状态 + 四入口 + 悬浮球开关 + LAN + 自启） ----

    private fun showShizukuPage(root: LinearLayout) {
        showSubPage(root, "shizuku", "dsh_settings_group_shizuku") {
            // 通道状态行：状态点 + 描述 + 一行提示。
            val stateHolder = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, DshUi.dp(this@SettingsActivity, 10), 0, DshUi.dp(this@SettingsActivity, 10))
            }
            stateHolder.addView(DshUi.stateDot(this@SettingsActivity, true))
            stateHolder.addView(android.widget.TextView(this@SettingsActivity).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(DshUi.dp(this@SettingsActivity, 10), 0, 0, 0)
            })
            tvShizuku = android.widget.TextView(this@SettingsActivity).apply {
                text = strKey("dsh_settings_shizuku_loading")
                setTextColor(DshUi.TEXT2)
                textSize = 14f
            }
            stateHolder.addView(tvShizuku)
            addView(stateHolder)
            tvShizukuHint = DshUi.caption(this@SettingsActivity, "")
            addView(tvShizukuHint)

            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_shield", strKey("dsh_settings_auth_shizuku"), onClick = {
                ShellAccess.requestPermission()
                refreshShizuku()
            }))
            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_terminal", strKey("dsh_settings_open_shizuku"), onClick = {
                ShellAccess.launchIntent()?.let { startActivity(it) }
                refreshShizuku()
            }))
            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_add", strKey("dsh_settings_install_shizuku"), onClick = {
                ShellAccess.playStoreIntent()?.let { startActivity(it) }
            }))
            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_engine", strKey("dsh_settings_dev_options"), onClick = {
                startActivity(ShellAccess.developerOptionsIntent())
            }))
            tvLanHost = DshUi.bodyText(this@SettingsActivity, "—").apply {
                setPadding(0, DshUi.dp(this@SettingsActivity, 10), 0, DshUi.dp(this@SettingsActivity, 10))
            }
            addView(tvLanHost)
            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_power", strKey("dsh_settings_lan_settings"), onClick = {
                showLanSettingsDialog()
            }))
            // 悬浮球开关从主页移入设置（主页去三按钮后入口保留）。
            addView(switchRowUi(strKey("dsh_floating_ball"), on = { v ->
                if (v) {
                    if (!FloatingBallService.hasPermission(this@SettingsActivity)) {
                        startActivity(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                        )
                        return@switchRowUi
                    }
                    startService(Intent(this@SettingsActivity, FloatingBallService::class.java))
                } else {
                    stopService(Intent(this@SettingsActivity, FloatingBallService::class.java))
                }
                toast(if (v) strKey("dsh_settings_enabled") else strKey("dsh_settings_disabled"))
            }, checked = FloatingBallService.isRunning()))
            addView(switchRowUi(strKey("dsh_settings_boot_label"), on = { v ->
                BootAccess.setEnabled(this@SettingsActivity, v)
                toast(if (v) strKey("dsh_settings_boot_on_toast") else strKey("dsh_settings_boot_off_toast"))
            }, checked = BootAccess.isEnabled(this@SettingsActivity)))
        }
        refreshShizuku()
        tvLanHost?.text = strKey("dsh_settings_lan_state") + ": " +
            (if (LanAccess.isEnabled(this)) strKeyFmt("dsh_settings_lan_on", LanAccess.getHost(this)) else strKey("dsh_settings_lan_off"))
    }

    /** 左标题、右侧自绘开关的行（Shizuku 页悬浮球/自启用）。 */
    private fun switchRowUi(label: String, on: (Boolean) -> Unit, checked: Boolean): LinearLayout {
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = DshUi.dp(this@SettingsActivity, 48)
            setPadding(0, DshUi.dp(this@SettingsActivity, 8), 0, DshUi.dp(this@SettingsActivity, 8))
        }
        holder.addView(android.widget.TextView(this).apply {
            this.text = label
            setTextColor(DshUi.TEXT)
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        holder.addView(DshUi.dshSwitch(this, label).apply {
            setChecked(checked, false)
            setOnCheckedChangeListener { c -> on(c) }
        })
        return holder
    }

    // ---- ④ 引擎 ----

    private fun showEnginePage(root: LinearLayout) {
        showSubPage(root, "engine", "dsh_settings_group_engine") {
            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_gauge", strKey("dsh_settings_open_engine_page"), onClick = {
                startActivity(
                    Intent(this@SettingsActivity, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_SHOW_ENGINE_PAGE, true),
                )
            }))
        }
    }

    // ---- ⑤ 自动化 ----

    private fun showAutomationPage(root: LinearLayout) {
        showSubPage(root, "automation", "dsh_settings_group_automation") {
            tvAutomationRules = DshUi.bodyText(this@SettingsActivity, "—").apply {
                setPadding(0, DshUi.dp(this@SettingsActivity, 10), 0, DshUi.dp(this@SettingsActivity, 10))
            }
            addView(tvAutomationRules)
            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_automation", strKey("dsh_settings_automation_open"), onClick = {
                startActivity(Intent(this@SettingsActivity, AutomationActivity::class.java))
            }))
        }
        refreshAutomationSummary()
    }

    // ---- ⑥ 诊断 ----

    private fun showDiagnosticsPage(root: LinearLayout) {
        showSubPage(root, "diagnostics", "dsh_settings_group_diagnostics") {
            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_doctor", strKey("dsh_settings_self_check"), onClick = {
                startActivity(
                    Intent(this@SettingsActivity, MainActivity::class.java)
                        .putExtra(MainActivity.EXTRA_SHOW_DOCTOR, true),
                )
            }))
            addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_doctor", strKey("dsh_settings_last_failure"), onClick = {
                val text = runCatching {
                    File(filesDir, "engine-last-failure.txt").readText().trim()
                }.getOrDefault("unknown (no failure record)")
                DshUi.darkDialog(
                    this@SettingsActivity,
                    strKey("dsh_settings_last_failure_title"),
                    body = { content ->
                        content.addView(DshUi.bodyText(this@SettingsActivity, text.ifBlank { strKey("dsh_settings_no_failure_record") }))
                    },
                    buttons = listOf(DshUi.BtnVariant.PRIMARY to (strKey("dsh_settings_ok") to {})),
                )
            }))
        }
    }

    // ---- Shizuku 区 ----

    private fun refreshShizuku() {
        worker.execute {
            val st = ShellAccess.state()
            postUi {
                tvShizuku?.text = ShellAccess.describe(st)
                tvShizukuHint?.text = st.hint
            }
        }
    }

    // ---- LAN 区 ----

    /** D-11 ② 口径弹窗：开关 + 风险披露 + 自选局域网 IP；保存后重启引擎（darkDialog 口径）。 */
    private fun showLanSettingsDialog() {
        val ips = LanAccess.enumerateLanIps()
        // 开关在 body 闭包内构建，保存闭包经 holder 读取其选中态。
        val swHolder = arrayOfNulls<android.widget.Switch>(1)
        DshUi.darkDialog(
            this, strKey("dsh_settings_lan_title"), { content ->
                swHolder[0] = android.widget.Switch(this).apply {
                    isChecked = LanAccess.isEnabled(this@SettingsActivity)
                    text = strKey("dsh_settings_lan_switch")
                }
                content.addView(swHolder[0])
                content.addView(DshUi.caption(this, strKey("dsh_settings_lan_risk")))
                if (ips.isNotEmpty() && LanAccess.getHost(this@SettingsActivity) !in ips) {
                    content.addView(DshUi.caption(this, strKeyFmt(
                        "dsh_settings_lan_saved_not_listed", LanAccess.getHost(this@SettingsActivity),
                    )))
                }
                content.addView(DshUi.bodyText(this, strKey("dsh_settings_lan_choose"), sizeSp = 13f))
                val spinner = Spinner(this)
                spinner.adapter = ArrayAdapter(
                    this, android.R.layout.simple_spinner_dropdown_item,
                    if (ips.isEmpty()) listOf(strKey("dsh_settings_lan_no_ip")) else ips,
                )
                content.addView(spinner)
                // 保存闭包需要选中态与所选 IP：holder 持有开关，spinner 位置经
                // 闭包捕获（spinner 是 body 内局部量，保存闭包同作用域可见）。
                swHolder[0]?.setOnCheckedChangeListener { _, _ -> Unit }
                lanSpinnerHolder[0] = spinner
            }, listOf(
                DshUi.BtnVariant.OUTLINE to (strKey("dsh_settings_cancel") to {}),
                DshUi.BtnVariant.PRIMARY to (strKey("dsh_settings_lan_save") to {
                    val host = if (swHolder[0]?.isChecked == true && ips.isNotEmpty()) {
                        ips[lanSpinnerHolder[0]?.selectedItemPosition ?: 0]
                    } else ""
                    LanAccess.setEnabled(this, swHolder[0]?.isChecked == true, host)
                    restartEngine()
                }),
            ),
        )
    }

    /** LAN 弹窗 spinner 持有（body 闭包局部量跨闭包读取）。 */
    private val lanSpinnerHolder = arrayOfNulls<Spinner>(1)

    /** 引擎重启使 --host/--trusted-host 生效（与 EngineManagementScreen.restartEngineNow 同口径）。 */
    private fun restartEngine() {
        worker.execute {
            runCatching {
                val intent = Intent(EngineService.ACTION_LISTEN).setPackage(packageName)
                stopService(intent)
                Thread.sleep(500)
                startService(intent)
            }
            postUi { toast(strKey("dsh_settings_saved_restart")) }
            postUi { toast(strKey("dsh_settings_saved_restarting")) }
        }
    }

    // ---- 公共 ----

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun postUi(block: () -> Unit) = runOnUiThread(block)

    companion object {
        const val REQUEST_RUNTIME = 0x4E51
        // t4：SETTINGS 类授权（系统面板）请求码——onActivityResult 按此重建当前页。
        const val REQ_SETTINGS = 0x4E52
        // t4：无障碍 / 通知使用权回读口径——本应用服务组件全名。
        const val COMPONENT_ACCESSIBILITY = "com.dsh.shell/.DshAccessibilityService"
        const val COMPONENT_NOTIF_LISTENER = "com.dsh.shell/.DshNotificationListener"
    }
}
