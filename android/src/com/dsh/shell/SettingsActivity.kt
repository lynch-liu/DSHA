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
import android.widget.TextView
import com.dsh.shell.trigger.RuleStore
import java.io.File
import java.util.concurrent.Executors

/**
 * 原生设置中心（精简重构版 · 4 大清晰入口，对齐 PRD v3.2 FR-UI-3 / FR-UI-12）：
 *   1. 权限与控制（permissions_control）：Shizuku·ADB 通道 + 手机能力五开关 + 权限清单与自启
 *   2. 引擎与连接（engine_connection）：引擎管理 + LAN 访问设置 + 悬浮球开关 + 诊断自检/失败日志
 *   3. 自动化（automation）：TriggerHub 规则摘要与管理入口
 *   4. App 经验记忆（app_notes）：按包名查看/编辑操作经验笔记
 *
 * 视觉规范（经 UiKit.kt 统一）：底 #151517 / 卡 #2C2C2E / 16dp 外边距 / 卡片内无双层框线、
 * 统一发丝线分隔符 / 所有同行元素严格垂直居中 / 所有弹窗显式 .show()。
 */
class SettingsActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "settings-page").apply { isDaemon = true }
    }

    private var tvShizuku: TextView? = null
    private var tvShizukuHint: TextView? = null
    private var shizukuDot: View? = null
    private var tvLanHost: TextView? = null
    private var tvPermissionSummary: TextView? = null
    private var tvAutomationRules: TextView? = null

    private var currentPage: String? = null
    private var contentRoot: LinearLayout? = null
    private val lanSpinnerHolder = arrayOfNulls<Spinner>(1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // AppContext 兜底注入，避免深链/adb 冷启动直达本页时崩溃。
        if (AppContext.get() == null) AppContext.set(applicationContext)
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(DshUi.BG)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(DshUi.BG)
            isFillViewport = true
            clipToPadding = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        val root = DshUi.page(this).apply {
            setPadding(0, 0, 0, DshUi.dp(this@SettingsActivity, 12))
        }
        scroll.addView(root)
        outer.addView(scroll)
        setContentView(outer)
        contentRoot = root
        DshUi.applySystemBarInsets(outer, topPadExtraDp = 4, bottomPadExtraDp = 16)
        outer.requestApplyInsets()
        showIndex(root)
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
        val page = currentPage ?: return
        val root = contentRoot ?: return
        openPageById(root, page)
    }

    private fun openPageById(root: LinearLayout, page: String) {
        when (page) {
            "permissions_control", "permissions", "capability", "shizuku" -> showPermissionsControlPage(root)
            "engine_connection", "engine", "diagnostics" -> showEngineConnectionPage(root)
            "automation" -> showAutomationPage(root)
            "app_notes" -> showAppNotesPage(root)
            else -> showIndex(root)
        }
    }

    // ---- 首页：4 个清晰分组卡片入口 ----

    private fun showIndex(root: LinearLayout) {
        currentPage = "index"
        root.removeAllViews()
        val padH = DshUi.dp(this, 16)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, DshUi.dp(this@SettingsActivity, 12), padH, DshUi.dp(this@SettingsActivity, 10))
            addView(DshUi.pageTitle(this@SettingsActivity, strKey("dsh_settings_title")))
            addView(DshUi.caption(this@SettingsActivity, strKey("dsh_settings_subtitle")).apply {
                setPadding(0, DshUi.dp(this@SettingsActivity, 4), 0, 0)
            })
        }
        root.addView(header)

        root.addView(DshUi.iconRow(
            this, "ic_dsh_shield", strKey("dsh_settings_group_permissions"),
            subtitle = "${strKey("dsh_settings_group_shizuku")} · ${strKey("dsh_settings_group_capabilities")}",
            onClick = { showPermissionsControlPage(root) },
        ))
        root.addView(DshUi.iconRow(
            this, "ic_dsh_gauge", strKey("dsh_settings_group_engine"),
            subtitle = "${strKey("dsh_settings_lan_settings")} · ${strKey("dsh_settings_group_diagnostics")}",
            onClick = { showEngineConnectionPage(root) },
        ))
        root.addView(DshUi.iconRow(
            this, "ic_dsh_automation", strKey("dsh_settings_group_automation"),
            subtitle = strKey("dsh_settings_group_automation_desc"),
            onClick = { showAutomationPage(root) },
        ))
        root.addView(DshUi.iconRow(
            this, "ic_dsh_edit", strKey("dsh_settings_apps_notes_title"),
            subtitle = strKey("dsh_settings_apps_note_hint"),
            onClick = { showAppNotesPage(root) },
        ))
    }

    // ---- 子页通用骨架（单行对齐顶栏：返回按钮 + 页标题） ----

    private fun showSubPage(root: LinearLayout, page: String, titleRes: String, build: LinearLayout.() -> Unit) {
        currentPage = page
        root.removeAllViews()
        val padH = DshUi.dp(this, 16)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, DshUi.dp(this@SettingsActivity, 8), padH, DshUi.dp(this@SettingsActivity, 8))
            val backBtn = DshUi.button(
                this@SettingsActivity, strKey("dsh_settings_back_arrow"), DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.SM,
            ) { showIndex(root) }.apply {
                compoundDrawablePadding = DshUi.dp(this@SettingsActivity, 4)
                val chevId = resources.getIdentifier("ic_dsh_chevron_left", "drawable", packageName)
                if (chevId != 0) setCompoundDrawablesRelativeWithIntrinsicBounds(chevId, 0, 0, 0)
            }
            addView(backBtn)
            addView(DshUi.pageTitle(this@SettingsActivity, strKey(titleRes)).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = DshUi.dp(this@SettingsActivity, 12)
                }
            })
        }
        root.addView(header)
        root.build()
    }

    // ---- 1. 权限与控制（Shizuku·ADB + 手机能力开关 + 权限清单） ----

    private fun showPermissionsControlPage(root: LinearLayout) {
        showSubPage(root, "permissions_control", "dsh_settings_group_permissions") {
            // Card A: Shizuku · ADB 通道
            addView(DshUi.sectionTitle(this@SettingsActivity, strKey("dsh_settings_group_shizuku")))
            val shkCard = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL }
            val stateRow = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, DshUi.dp(this@SettingsActivity, 4), 0, DshUi.dp(this@SettingsActivity, 2))
            }
            shizukuDot = DshUi.stateDot(this@SettingsActivity, false)
            stateRow.addView(shizukuDot)
            tvShizuku = DshUi.bodyText(this@SettingsActivity, strKey("dsh_settings_shizuku_loading"), DshUi.TEXT, 14f).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = DshUi.dp(this@SettingsActivity, 8)
                }
            }
            stateRow.addView(tvShizuku)
            shkCard.addView(stateRow)
            tvShizukuHint = DshUi.caption(this@SettingsActivity, "").apply {
                setPadding(0, DshUi.dp(this@SettingsActivity, 2), 0, DshUi.dp(this@SettingsActivity, 6))
            }
            shkCard.addView(tvShizukuHint)
            shkCard.addView(DshUi.divider(this@SettingsActivity))
            shkCard.addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_shield", strKey("dsh_settings_auth_shizuku"), inCard = true, onClick = {
                ShellAccess.requestPermission()
                refreshShizuku()
            }))
            shkCard.addView(DshUi.divider(this@SettingsActivity))
            shkCard.addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_terminal", strKey("dsh_settings_open_shizuku"), inCard = true, onClick = {
                ShellAccess.launchIntent()?.let { startActivity(it) }
                refreshShizuku()
            }))
            shkCard.addView(DshUi.divider(this@SettingsActivity))
            shkCard.addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_add", strKey("dsh_settings_install_shizuku"), inCard = true, onClick = {
                ShellAccess.playStoreIntent()?.let { startActivity(it) }
            }))
            shkCard.addView(DshUi.divider(this@SettingsActivity))
            shkCard.addView(DshUi.iconRow(this@SettingsActivity, "ic_dsh_engine", strKey("dsh_settings_dev_options"), inCard = true, onClick = {
                startActivity(ShellAccess.developerOptionsIntent())
            }))
            addView(DshUi.card(this@SettingsActivity, shkCard))

            // Card B: 手机能力五开关
            addView(DshUi.sectionTitle(this@SettingsActivity, strKey("dsh_settings_group_capabilities")))
            val capCard = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL }
            CapabilityStore.GROUP_ORDER.forEachIndexed { idx, group ->
                if (idx > 0) capCard.addView(DshUi.divider(this@SettingsActivity))
                val label = capabilityLabel(group)
                val hint = capabilityHint(group)
                val enabled = CapabilityStore.isEnabled(this@SettingsActivity, group)
                capCard.addView(switchRowUi(
                    label = label,
                    hint = hint,
                    checked = enabled,
                    on = { on ->
                        CapabilityStore.setEnabled(this@SettingsActivity, group, on)
                        toast(if (on) strKey("dsh_settings_cap_gate_on") else strKey("dsh_settings_cap_gate_off"))
                    },
                ))
            }
            addView(DshUi.card(this@SettingsActivity, capCard))

            // Card C: 系统权限与自启开关
            addView(DshUi.sectionTitle(this@SettingsActivity, strKey("dsh_settings_group_permissions_desc")))
            val permCard = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL }
            permCard.addView(permissionSummaryRow())
            PermissionCatalog.all.forEach { item ->
                permCard.addView(DshUi.divider(this@SettingsActivity))
                permissionRow(permCard, item)
            }
            addView(DshUi.card(this@SettingsActivity, permCard))
        }
        refreshShizuku()
        refreshPermissionSummary()
    }

    private fun permissionSummaryRow(): LinearLayout {
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, DshUi.dp(this@SettingsActivity, 4), 0, DshUi.dp(this@SettingsActivity, 6))
        }
        holder.addView(DshUi.stateDot(this, true))
        tvPermissionSummary = DshUi.bodyText(this, strKeyFmt("dsh_settings_perm_summary", 0, 0), DshUi.TEXT2, 13f).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = DshUi.dp(this@SettingsActivity, 8)
            }
        }
        holder.addView(tvPermissionSummary)
        return holder
    }

    private fun permissionRow(parent: LinearLayout, item: PermissionItem) {
        val granted = statusOf(item) == "granted"
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = DshUi.dp(this@SettingsActivity, 52)
            setPadding(0, DshUi.dp(this@SettingsActivity, 8), 0, DshUi.dp(this@SettingsActivity, 8))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = DshUi.dp(this@SettingsActivity, 12)
            }
        }
        textCol.addView(TextView(this).apply {
            text = item.displayTitle(this@SettingsActivity)
            setTextColor(DshUi.TEXT)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        })
        textCol.addView(TextView(this).apply {
            text = item.displayPurpose(this@SettingsActivity)
            setTextColor(DshUi.TEXT3)
            textSize = 12f
            setPadding(0, DshUi.dp(this@SettingsActivity, 2), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        })
        holder.addView(textCol)
        when {
            item.kind == PermissionKind.TOGGLE -> {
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
                state.addView(TextView(this).apply {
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

    // ---- 2. 引擎与连接（引擎管理 + LAN 访问 + 悬浮球 + 诊断） ----

    private fun showEngineConnectionPage(root: LinearLayout) {
        showSubPage(root, "engine_connection", "dsh_settings_group_engine") {
            addView(DshUi.sectionTitle(this@SettingsActivity, strKey("dsh_settings_group_engine")))
            val engCard = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL }
            engCard.addView(DshUi.iconRow(
                this@SettingsActivity, "ic_dsh_gauge", strKey("dsh_settings_open_engine_page"),
                inCard = true,
                onClick = {
                    startActivity(
                        Intent(this@SettingsActivity, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_SHOW_ENGINE_PAGE, true),
                    )
                },
            ))
            engCard.addView(DshUi.divider(this@SettingsActivity))
            tvLanHost = DshUi.caption(this@SettingsActivity, "—", DshUi.TEXT2).apply {
                setPadding(0, DshUi.dp(this@SettingsActivity, 8), 0, DshUi.dp(this@SettingsActivity, 2))
            }
            engCard.addView(tvLanHost)
            engCard.addView(DshUi.iconRow(
                this@SettingsActivity, "ic_dsh_power", strKey("dsh_settings_lan_settings"),
                inCard = true,
                onClick = { showLanSettingsDialog() },
            ))
            engCard.addView(DshUi.divider(this@SettingsActivity))
            engCard.addView(switchRowUi(
                label = strKey("dsh_floating_ball"),
                hint = null,
                checked = FloatingBallService.isRunning(),
                on = { v ->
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
                },
            ))
            addView(DshUi.card(this@SettingsActivity, engCard))

            addView(DshUi.sectionTitle(this@SettingsActivity, strKey("dsh_settings_group_diagnostics")))
            val diagCard = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL }
            diagCard.addView(DshUi.iconRow(
                this@SettingsActivity, "ic_dsh_doctor", strKey("dsh_settings_self_check"),
                inCard = true,
                onClick = {
                    startActivity(
                        Intent(this@SettingsActivity, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_SHOW_DOCTOR, true),
                    )
                },
            ))
            diagCard.addView(DshUi.divider(this@SettingsActivity))
            diagCard.addView(DshUi.iconRow(
                this@SettingsActivity, "ic_dsh_doctor", strKey("dsh_settings_last_failure"),
                inCard = true,
                onClick = {
                    val text = runCatching {
                        File(filesDir, "engine-last-failure.txt").readText().trim()
                    }.getOrDefault("unknown (no failure record)")
                    DshUi.darkDialog(
                        this@SettingsActivity,
                        strKey("dsh_settings_last_failure_title"),
                        body = { content ->
                            content.addView(DshUi.bodyText(
                                this@SettingsActivity,
                                text.ifBlank { strKey("dsh_settings_no_failure_record") },
                            ))
                        },
                        buttons = listOf(DshUi.BtnVariant.PRIMARY to (strKey("dsh_settings_ok") to {})),
                    ).show()
                },
            ))
            addView(DshUi.card(this@SettingsActivity, diagCard))
        }
        updateLanSummary()
    }

    // ---- 3. 自动化 ----

    private fun showAutomationPage(root: LinearLayout) {
        showSubPage(root, "automation", "dsh_settings_group_automation") {
            val card = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL }
            tvAutomationRules = DshUi.bodyText(this@SettingsActivity, "—", DshUi.TEXT2, 14f).apply {
                setPadding(0, DshUi.dp(this@SettingsActivity, 4), 0, DshUi.dp(this@SettingsActivity, 8))
            }
            card.addView(tvAutomationRules)
            card.addView(DshUi.divider(this@SettingsActivity))
            card.addView(DshUi.iconRow(
                this@SettingsActivity, "ic_dsh_automation", strKey("dsh_settings_automation_open"),
                inCard = true,
                onClick = { startActivity(Intent(this@SettingsActivity, AutomationActivity::class.java)) },
            ))
            addView(DshUi.card(this@SettingsActivity, card))
        }
        refreshAutomationSummary()
    }

    // ---- 4. App 经验记忆 ----

    private fun showAppNotesPage(root: LinearLayout) {
        showSubPage(root, "app_notes", "dsh_settings_apps_notes_title") {
            val card = LinearLayout(this@SettingsActivity).apply { orientation = LinearLayout.VERTICAL }
            card.addView(DshUi.buttonRow(
                this@SettingsActivity,
                secondary = { showAppNotesPage(root) },
                secondaryLabel = strKey("dsh_settings_apps_refresh"),
                inCard = true,
            ))
            val list = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            card.addView(list)
            addView(DshUi.card(this@SettingsActivity, card))
            worker.execute {
                val grouped = runCatching {
                    AppNotesStore.listNotes(this@SettingsActivity)
                        .filter { it.pkg.isNotBlank() }
                        .groupBy { it.pkg }
                        .map { (pkg, notes) ->
                            val latest = notes.maxByOrNull { it.updatedAtMs ?: 0L }
                            val label = runCatching {
                                packageManager.getApplicationLabel(
                                    packageManager.getApplicationInfo(pkg, 0),
                                ).toString()
                            }.getOrDefault(pkg)
                            Triple(AppInfo(pkg, label), latest?.text.orEmpty(), latest?.updatedAtMs ?: 0L)
                        }
                        .sortedByDescending { it.third }
                }.getOrDefault(emptyList())
                postUi {
                    if (grouped.isEmpty()) {
                        list.addView(DshUi.divider(this@SettingsActivity))
                        list.addView(DshUi.caption(this@SettingsActivity, strKey("dsh_settings_apps_notes_empty")).apply {
                            setPadding(0, DshUi.dp(this@SettingsActivity, 10), 0, DshUi.dp(this@SettingsActivity, 6))
                        })
                    }
                    grouped.forEach { (app, noteText, _) ->
                        list.addView(DshUi.divider(this@SettingsActivity))
                        list.addView(appNoteRow(root, app, noteText))
                    }
                }
            }
        }
    }

    private fun appNoteRow(root: LinearLayout, app: AppInfo, currentNote: String): LinearLayout {
        val ctx = this
        val holder = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            minimumHeight = DshUi.dp(ctx, 52)
            setPadding(0, DshUi.dp(ctx, 10), 0, DshUi.dp(ctx, 10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        holder.addView(TextView(ctx).apply {
            text = "${app.label}（${app.packageName}）"
            setTextColor(DshUi.TEXT)
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val noteView = TextView(ctx).apply {
            text = currentNote.ifBlank { strKey("dsh_settings_apps_note_never") }
            setTextColor(DshUi.TEXT3)
            textSize = 12f
            setPadding(0, DshUi.dp(ctx, 3), 0, 0)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        holder.addView(noteView)
        holder.setOnClickListener {
            val edit = EditText(ctx).apply {
                setText(currentNote)
                hint = strKey("dsh_settings_apps_note_hint")
                setHintTextColor(DshUi.TEXT4)
                setTextColor(DshUi.TEXT)
                setSingleLine(false)
                setLines(4)
                gravity = Gravity.TOP or Gravity.START
                background = DshUi.rounded(ctx, DshUi.INPUT, 12, DshUi.BORDER_MID)
                setPadding(DshUi.dp(ctx, 12), DshUi.dp(ctx, 10), DshUi.dp(ctx, 12), DshUi.dp(ctx, 10))
            }
            DshUi.darkDialog(
                ctx, strKeyFmt("dsh_settings_apps_note_edit_title", app.label),
                body = { content -> content.addView(edit) },
                buttons = listOf(
                    DshUi.BtnVariant.OUTLINE to (strKey("dsh_settings_cancel") to {}),
                    DshUi.BtnVariant.PRIMARY to (strKey("dsh_settings_apps_note_save") to {
                        val text = edit.text.toString().trim()
                        when (val r = AppNotesStore.putNoteForPkg(this@SettingsActivity, app.packageName, text)) {
                            is AppNotesStore.PutOutcome.Saved -> {
                                toast(strKey("dsh_settings_apps_note_saved"))
                                showAppNotesPage(root)
                            }
                            is AppNotesStore.PutOutcome.Duplicate -> toast(
                                strKeyFmt("dsh_settings_apps_note_duplicate", r.note.text),
                            )
                            is AppNotesStore.PutOutcome.Rejected -> toast(r.message)
                            is AppNotesStore.PutOutcome.NotFound -> toast(r.id)
                        }
                    }),
                ),
            ).show()
        }
        return holder
    }

    // ---- 通用对齐开关行（左标题+可选说明，右垂直居中 DshSwitch） ----

    private fun switchRowUi(label: String, hint: String?, checked: Boolean, on: (Boolean) -> Unit): LinearLayout {
        val holder = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = DshUi.dp(this@SettingsActivity, 48)
            setPadding(0, DshUi.dp(this@SettingsActivity, 8), 0, DshUi.dp(this@SettingsActivity, 8))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = DshUi.dp(this@SettingsActivity, 12)
            }
        }
        textCol.addView(TextView(this).apply {
            this.text = label
            setTextColor(DshUi.TEXT)
            textSize = 14f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        })
        if (!hint.isNullOrBlank()) {
            textCol.addView(DshUi.caption(this, hint, DshUi.TEXT3).apply {
                setPadding(0, DshUi.dp(this@SettingsActivity, 2), 0, 0)
            })
        }
        holder.addView(textCol)
        holder.addView(DshUi.dshSwitch(this, label).apply {
            setChecked(checked, false)
            setOnCheckedChangeListener { c -> on(c) }
        })
        return holder
    }

    // ---- 授权与状态刷新 ----

    private fun onAuthorize(item: PermissionItem) {
        when (item.kind) {
            PermissionKind.RUNTIME -> requestPermissions(
                item.runtimePermissions, REQUEST_RUNTIME + PermissionCatalog.all.indexOf(item),
            )
            PermissionKind.SETTINGS -> {
                val intent = Intent(item.settingsAction).apply {
                    item.settingsData?.let { data = it }
                }
                runCatching {
                    startActivityForResult(intent, REQ_SETTINGS)
                }.onFailure {
                    runCatching {
                        startActivityForResult(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
                            REQ_SETTINGS,
                        )
                    }.onFailure { e ->
                        toast(e.message ?: item.displayTitle(this))
                    }
                }
            }
            PermissionKind.ALWAYS_GRANTED, PermissionKind.TOGGLE -> Unit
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
            val root = contentRoot ?: return
            openPageById(root, currentPage ?: "index")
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

    private fun refreshAutomationSummary() {
        val enabled = runCatching { RuleStore(this).all().count { it.enabled } }.getOrDefault(0)
        tvAutomationRules?.text = strKeyFmt("dsh_settings_automation_count", enabled)
    }

    private fun updateLanSummary() {
        tvLanHost?.text = strKey("dsh_settings_lan_state") + ": " +
            (if (LanAccess.isEnabled(this)) strKeyFmt("dsh_settings_lan_on", LanAccess.getHost(this)) else strKey("dsh_settings_lan_off"))
    }

    private fun statusOf(item: PermissionItem): String {
        return when (item.kind) {
            PermissionKind.ALWAYS_GRANTED -> "granted"
            PermissionKind.TOGGLE -> if (BootAccess.isEnabled(this)) "granted" else "idle"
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
                    "files" -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                            Environment.isExternalStorageManager()
                        ) "granted" else "idle"
                    }
                    "write_settings" -> if (Settings.System.canWrite(this)) "granted" else "idle"
                    "accessibility" -> {
                        val svc = Settings.Secure.getString(contentResolver, "enabled_accessibility_services")
                        if (PermissionMatch.isComponentEnabled(svc, packageName, COMPONENT_ACCESSIBILITY_CLASS)) "granted" else "idle"
                    }
                    "notif_access" -> {
                        val nl = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
                        if (PermissionMatch.isComponentEnabled(nl, packageName, COMPONENT_NOTIF_LISTENER_CLASS)) "granted" else "idle"
                    }
                    else -> "idle"
                }
            }
        }
    }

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

    private fun refreshShizuku() {
        worker.execute {
            val st = ShellAccess.state()
            val ready = st.ready
            postUi {
                val desc = ShellAccess.describe(st)
                tvShizuku?.text = desc
                val showHint = st.hint.isNotBlank() && !desc.contains(st.hint)
                tvShizukuHint?.text = if (showHint) st.hint else ""
                tvShizukuHint?.visibility = if (showHint) View.VISIBLE else View.GONE
                (shizukuDot as? StateDotView)?.setColor(if (ready) DshUi.OK else DshUi.MUTED)
            }
        }
    }

    // ---- LAN 弹窗（显式 .show() + 统一自绘开关） ----

    private fun showLanSettingsDialog() {
        val ips = LanAccess.enumerateLanIps()
        var lanEnabled = LanAccess.isEnabled(this)
        DshUi.darkDialog(
            this, strKey("dsh_settings_lan_title"),
            body = { content ->
                content.addView(switchRowUi(
                    label = strKey("dsh_settings_lan_switch"),
                    hint = null,
                    checked = lanEnabled,
                    on = { v -> lanEnabled = v },
                ))
                content.addView(DshUi.caption(this, strKey("dsh_settings_lan_risk")).apply {
                    setPadding(0, DshUi.dp(this@SettingsActivity, 4), 0, DshUi.dp(this@SettingsActivity, 8))
                })
                if (ips.isNotEmpty() && LanAccess.getHost(this@SettingsActivity) !in ips) {
                    content.addView(DshUi.caption(this, strKeyFmt(
                        "dsh_settings_lan_saved_not_listed", LanAccess.getHost(this@SettingsActivity),
                    )))
                }
                content.addView(DshUi.bodyText(this, strKey("dsh_settings_lan_choose"), DshUi.TEXT2, 13f).apply {
                    setPadding(0, DshUi.dp(this@SettingsActivity, 6), 0, DshUi.dp(this@SettingsActivity, 4))
                })
                val spinner = Spinner(this).apply {
                    background = DshUi.rounded(this@SettingsActivity, DshUi.INPUT, 10, DshUi.BORDER_MID)
                    setPadding(DshUi.dp(this@SettingsActivity, 8), DshUi.dp(this@SettingsActivity, 4), DshUi.dp(this@SettingsActivity, 8), DshUi.dp(this@SettingsActivity, 4))
                }
                spinner.adapter = ArrayAdapter(
                    this, android.R.layout.simple_spinner_dropdown_item,
                    if (ips.isEmpty()) listOf(strKey("dsh_settings_lan_no_ip")) else ips,
                )
                content.addView(spinner)
                lanSpinnerHolder[0] = spinner
            },
            buttons = listOf(
                DshUi.BtnVariant.OUTLINE to (strKey("dsh_settings_cancel") to {}),
                DshUi.BtnVariant.PRIMARY to (strKey("dsh_settings_lan_save") to {
                    val host = if (lanEnabled && ips.isNotEmpty()) {
                        ips[lanSpinnerHolder[0]?.selectedItemPosition ?: 0]
                    } else ""
                    LanAccess.setEnabled(this, lanEnabled, host)
                    updateLanSummary()
                    restartEngine()
                }),
            ),
        ).show()
    }

    private fun restartEngine() {
        worker.execute {
            runCatching {
                val intent = Intent(EngineService.ACTION_LISTEN).setPackage(packageName)
                stopService(intent)
                Thread.sleep(500)
                startService(intent)
            }
            postUi { toast(strKey("dsh_settings_saved_restart")) }
        }
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun postUi(block: () -> Unit) = runOnUiThread(block)

    companion object {
        const val REQUEST_RUNTIME = 0x4E51
        const val REQ_SETTINGS = 0x4E52
        const val COMPONENT_ACCESSIBILITY = "com.dsh.shell/.DshAccessibilityService"
        const val COMPONENT_NOTIF_LISTENER = "com.dsh.shell/.DshNotificationListener"
        const val COMPONENT_ACCESSIBILITY_CLASS = "com.dsh.shell.DshAccessibilityService"
        const val COMPONENT_NOTIF_LISTENER_CLASS = "com.dsh.shell.DshNotificationListener"
    }
}
