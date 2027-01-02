package com.dsh.shell

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * t71：DSH-Android 原生风格 UI 组件库（纯代码构建，无 layout XML）。
 * 色板数值全部抄自 repo/docs/specs/dsh-android-ui-study.md §1（233–238 行）。
 * 设置页（SettingsActivity）与引擎管理页（EngineManagementScreen）共用本文件，
 * 保证全应用一套视觉：底 #151517 / 卡片 #2C2C2E / 发丝线 0.5dp。
 */
internal object DshUi {
    // ── 色板（§1.1 底与面）──
    const val BG = 0xFF151517.toInt()            // 应用底
    const val SURFACE = 0xFF2C2C2E.toInt()       // 卡片 / 弹窗
    const val SURFACE_ALT = 0xFF1B1B1C.toInt()    // 代码块 / 日志卡底
    const val INPUT = 0xFF353638.toInt()         // 输入框 / 选中态
    const val BORDER = 0x0FFFFFFF.toInt()        // 发丝线 0.5dp（最弱）
    const val BORDER_MID = 0x1FFFFFFF.toInt()     // 发丝线 0.5dp（弱）
    const val BORDER_STRONG = 0x29FFFFFF.toInt()  // 发丝线 0.5dp（中）
    const val BORDER_DIALOG = 0x33FFFFFF.toInt()  // 发丝线 0.5dp（强，弹窗描边）
    const val PRESSED = 0x24FFFFFF.toInt()        // 按下态
    const val OVERLAY = 0x80000000.toInt()        // 遮罩

    // ── 文字四级（§1.2）──
    const val TEXT = 0xFFF9FAFB.toInt()   // 一级：标题
    const val TEXT2 = 0xFFCFD3D6.toInt()  // 二级：正文
    const val TEXT3 = 0xFFADB2B8.toInt()   // 三级：辅助
    const val TEXT4 = 0xFF81858C.toInt()   // 四级：占位 / 弱

    // ── 功能色（§1.3）──
    const val INFO = 0xFF7AAAFF.toInt()     // 主强调 / 选中
    const val INFO_DEEP = 0xFF7D9ADF.toInt() // 次强调
    const val INFO_BG = 0xFF34415B.toInt()   // 蓝淡底
    const val OK = 0xFF22C55E.toInt()       // 成功 / 在线
    const val WARN = 0xFFF59E0B.toInt()      // 警告
    const val ERR = 0xFFF25A5A.toInt()       // 危险 / 失败
    const val MUTED = 0xFF545557.toInt()     // 中性灰

    // ── 开关（§1.4）──
    const val SWITCH_ON = 0xFF7AAAFF.toInt()
    const val SWITCH_OFF_TRACK = 0xFF43454A.toInt()
    const val SWITCH_OFF_THUMB = 0xFFADB2B8.toInt()
    const val BTN_TEXT = 0xFF0F1115.toInt()  // 主按钮字色

    const val ICON = 0xFFADB2B8.toInt()      // 图标默认色（矢量资源自带 tint）

    // ── 尺寸（§1.5）──
    enum class BtnSize { SM, MD, LG }
    enum class BtnVariant { PRIMARY, OUTLINE, GHOST, DANGER, INFO }

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun px(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** 圆角矩形背景（发丝线描边由调用方决定是否叠加）。 */
    fun rounded(
        ctx: Context,
        fill: Int,
        radiusDp: Int,
        strokeColor: Int? = null,
        strokeDp: Float = 0.5f,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fill)
        cornerRadius = dp(ctx, radiusDp).toFloat()
        if (strokeColor != null) {
            setStroke(px(ctx, strokeDp), strokeColor)
        }
    }

    /** 页面容器：底 #151517，竖向。 */
    fun page(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(BG)
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    /** 卡片：#2C2C2E、R16、0.5dp #1FFFFFFF 描边（统一左右 16dp、上下 12dp 内边距）。 */
    fun card(ctx: Context, child: View, padDp: Int = 16): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setBackground(rounded(ctx, SURFACE, 16, BORDER_MID))
        setPadding(dp(ctx, padDp), dp(ctx, 12), dp(ctx, padDp), dp(ctx, 12))
        addView(child)
        layoutParams = MarginLayoutParams(ctx).apply {
            leftMargin = dp(ctx, 16); rightMargin = dp(ctx, 16)
            topMargin = dp(ctx, 6); bottomMargin = dp(ctx, 6)
        }
    }

    /** 卡片内发丝线分隔符。 */
    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(BORDER)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, px(ctx, 0.5f).coerceAtLeast(1),
        ).apply {
            topMargin = dp(ctx, 4); bottomMargin = dp(ctx, 4)
        }
    }

    /** 代码卡（§1.6 CodeCard）：R16、codeBlock 底 #1B1B1C、0.5dp borderL1 描边；可选顶部横幅。 */
    fun codeCard(ctx: Context, child: View, banner: String? = null): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(rounded(ctx, SURFACE_ALT, 16, BORDER))
            setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12))
            if (banner != null) {
                addView(TextView(ctx).apply {
                    text = banner
                    setTextColor(TEXT3)
                    textSize = 11f
                    setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.NORMAL)
                    setPadding(dp(ctx, 4), 0, dp(ctx, 4), 0)
                })
                addView(android.view.View(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 8),
                    )
                })
            }
            addView(child)
            layoutParams = MarginLayoutParams(ctx).apply {
                leftMargin = dp(ctx, 16); rightMargin = dp(ctx, 16)
                topMargin = dp(ctx, 8); bottomMargin = dp(ctx, 8)
            }
        }

    /** 分节标题：13sp 辅助色；inCard=true 时左右边距归零与卡片正文齐平。 */
    fun sectionTitle(ctx: Context, text: String, inCard: Boolean = false): TextView = TextView(ctx).apply {
        this.text = text
        setTextColor(TEXT3)
        textSize = 13f
        setLineSpacing(0f, 1.3f)
        setPadding(0, dp(ctx, 12), 0, dp(ctx, 4))
        layoutParams = MarginLayoutParams(ctx).apply {
            val h = if (inCard) 0 else dp(ctx, 16)
            leftMargin = h; rightMargin = h
        }
    }

    /** 页面标题（顶栏用）：20sp/28 TEXT。 */
    fun pageTitle(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextColor(TEXT)
        textSize = 20f
        setLineSpacing(0f, 1.4f)
        setSingleLine(true)
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    /** 正文：14sp/22 TEXT2。 */
    fun bodyText(ctx: Context, text: String, color: Int = TEXT2, sizeSp: Float = 14f): TextView =
        TextView(ctx).apply {
            this.text = text
            setTextColor(color)
            this.textSize = sizeSp
            setLineSpacing(0f, 1.4f)
        }

    /** 辅助文案：12sp/18 TEXT3。 */
    fun caption(ctx: Context, text: String, color: Int = TEXT3): TextView = bodyText(ctx, text, color, 12f)

    /** 按钮行：次=Outline Md、主=Primary Md，右对齐，按钮间 8dp（末按钮贴齐右缘）。 */
    fun buttonRow(
        ctx: Context,
        secondary: ((View) -> Unit)? = null,
        secondaryLabel: String? = null,
        primary: ((View) -> Unit)? = null,
        primaryLabel: String? = null,
        danger: ((View) -> Unit)? = null,
        dangerLabel: String? = null,
        inCard: Boolean = false,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(0, dp(ctx, 12), 0, if (inCard) dp(ctx, 4) else dp(ctx, 12))
        var added = 0
        fun addStyled(label: String, variant: BtnVariant, cb: (View) -> Unit) {
            val btn = button(ctx, label, variant, BtnSize.MD, cb)
            if (added > 0) {
                (btn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(ctx, 8)
            }
            addView(btn)
            added++
        }
        if (secondary != null && secondaryLabel != null) {
            addStyled(secondaryLabel, BtnVariant.OUTLINE, secondary)
        }
        if (primary != null && primaryLabel != null) {
            addStyled(primaryLabel, BtnVariant.PRIMARY, primary)
        }
        if (danger != null && dangerLabel != null) {
            addStyled(dangerLabel, BtnVariant.DANGER, danger)
        }
        layoutParams = MarginLayoutParams(ctx).apply {
            val h = if (inCard) 0 else dp(ctx, 16)
            leftMargin = h; rightMargin = h
        }
    }

    /**
     * 按钮五变体三尺寸（§1.6）。
     * Primary=白底 #F9FAFB+黑字 #0F1115；Outline=透明+0.5dp #29FFFFFF 描边；
     * Ghost=透明无描边；Danger=#F25A5A 白字；Info=#7AAAFF 白字。
     * 默认 WRAP_CONTENT，避免在竖向容器或单按钮行内出现宽 0 或偏位。
     */
    fun button(
        ctx: Context,
        label: String,
        variant: BtnVariant,
        size: BtnSize = BtnSize.MD,
        onClick: (View) -> Unit,
    ): TextView {
        return TextView(ctx).apply {
            this.text = label
            textSize = when (size) { BtnSize.SM -> 12f; BtnSize.LG -> 14f; else -> 14f }
            setSingleLine(true)
            setTextColor(when (variant) {
                BtnVariant.PRIMARY -> BTN_TEXT
                BtnVariant.OUTLINE, BtnVariant.GHOST -> TEXT
                BtnVariant.DANGER, BtnVariant.INFO -> 0xFFFFFFFF.toInt()
            })
            gravity = Gravity.CENTER
            minHeight = dp(ctx, when (size) { BtnSize.SM -> 36; BtnSize.LG -> 48; else -> 42 })
            val radius = when (size) { BtnSize.SM -> 8; BtnSize.LG -> 16; else -> 12 }
            val padH = when (size) { BtnSize.SM -> 12; BtnSize.LG -> 24; else -> 16 }
            val padV = when (size) { BtnSize.SM -> 6; BtnSize.LG -> 12; else -> 9 }
            setPadding(dp(ctx, padH), dp(ctx, padV), dp(ctx, padH), dp(ctx, padV))
            background = when (variant) {
                BtnVariant.PRIMARY -> rounded(ctx, 0xFFF9FAFB.toInt(), radius)
                BtnVariant.OUTLINE -> rounded(ctx, 0x00000000, radius, BORDER_STRONG)
                BtnVariant.GHOST -> rounded(ctx, 0x00000000, radius)
                BtnVariant.DANGER -> rounded(ctx, ERR, radius)
                BtnVariant.INFO -> rounded(ctx, INFO, radius)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener { onClick(this) }
            contentDescription = label
        }
    }

    /** 带图标前缀的行容器：inCard=false 为独立卡片行，inCard=true 为卡片内齐平无边框行。 */
    fun iconRow(
        ctx: Context,
        iconRes: String,
        title: String,
        onClick: () -> Unit,
        subtitle: String? = null,
        inCard: Boolean = false,
        showChevron: Boolean = true,
        trailing: (LinearLayout) -> Unit = {},
    ): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            if (inCard) {
                minimumHeight = dp(ctx, 48)
                setPadding(0, dp(ctx, 12), 0, dp(ctx, 12))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            } else {
                minimumHeight = dp(ctx, 56)
                background = rounded(ctx, SURFACE, 16, BORDER_MID)
                setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
                layoutParams = MarginLayoutParams(ctx).apply {
                    leftMargin = dp(ctx, 16); rightMargin = dp(ctx, 16)
                    topMargin = dp(ctx, 6); bottomMargin = dp(ctx, 6)
                }
            }
        }
        val s = dp(ctx, 20)
        val icon = android.widget.ImageView(ctx).apply {
            val id = ctx.resources.getIdentifier(iconRes, "drawable", ctx.packageName)
            if (id != 0) setImageResource(id)
            setImageTintList(android.content.res.ColorStateList.valueOf(ICON))
            layoutParams = LinearLayout.LayoutParams(s, s)
        }
        row.addView(icon)
        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(ctx, 12)
                marginEnd = dp(ctx, 12)
            }
        }
        textCol.addView(bodyText(ctx, title, TEXT, if (inCard) 15f else 16f))
        if (!subtitle.isNullOrBlank()) {
            textCol.addView(caption(ctx, subtitle, TEXT3).apply {
                setPadding(0, dp(ctx, 2), 0, 0)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        row.addView(textCol)
        trailing(row)
        if (showChevron) {
            val chevId = ctx.resources.getIdentifier("ic_dsh_chevron_right", "drawable", ctx.packageName)
            if (chevId != 0) {
                row.addView(android.widget.ImageView(ctx).apply {
                    setImageResource(chevId)
                    setImageTintList(android.content.res.ColorStateList.valueOf(TEXT4))
                    val cs = dp(ctx, 18)
                    layoutParams = LinearLayout.LayoutParams(cs, cs).apply {
                        marginStart = dp(ctx, 4)
                    }
                })
            }
        }
        return row
    }

    /** 深色自绘弹窗（R28、#2C2C2E、0.5dp #33FFFFFF 描边、24dp 内边距；透明窗口无方框残影）。 */
    fun darkDialog(
        ctx: Context,
        title: String,
        body: ((LinearLayout) -> Unit)? = null,
        buttons: List<Pair<BtnVariant, Pair<String, () -> Unit>>>,
    ): Dialog {
        val dialog = Dialog(ctx)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val holder = arrayOfNulls<Dialog>(1)
        holder[0] = dialog
        dialog.setContentView(dialogContent(ctx, title, body, buttons) { holder[0] })
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setDimAmount(0.55f)
            setLayout(
                (ctx.resources.displayMetrics.widthPixels * 0.90f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setDecorFitsSystemWindows(false)
            }
        }
        return dialog
    }

    private fun dialogContent(
        ctx: Context,
        title: String,
        body: ((LinearLayout) -> Unit)?,
        buttons: List<Pair<BtnVariant, Pair<String, () -> Unit>>>,
        dialogOf: () -> Dialog?,
    ): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackground(rounded(ctx, SURFACE, 28, BORDER_DIALOG))
            setPadding(dp(ctx, 24), dp(ctx, 24), dp(ctx, 24), dp(ctx, 16))
        }
        root.addView(pageTitle(ctx, title).also {
            it.setPadding(0, 0, 0, dp(ctx, 12))
        })
        if (body != null) {
            val bodyHost = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
            }
            body(bodyHost)
            root.addView(bodyHost)
        }
        if (buttons.isNotEmpty()) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                setPadding(0, dp(ctx, 16), 0, 0)
            }
            buttons.forEachIndexed { idx, entry ->
                val (variant, buttonDef) = entry
                val (label, onClick) = buttonDef
                val btn = button(ctx, label, variant, BtnSize.MD) { _ ->
                    onClick()
                    dialogOf()?.dismiss()
                }
                if (idx > 0) {
                    (btn.layoutParams as LinearLayout.LayoutParams).marginStart = dp(ctx, 8)
                }
                row.addView(btn)
            }
            root.addView(row)
        }
        return root
    }

    /** 便捷确认框：Cancel=Outline Md，Confirm=Primary Md。 */
    fun confirmDialog(
        ctx: Context,
        title: String,
        message: String,
        okLabel: String = ctx.strKey("dsh_settings_ok"),
        onConfirm: () -> Unit,
    ): Dialog = darkDialog(
        ctx, title,
        body = { host ->
            host.addView(bodyText(ctx, message))
        },
        buttons = listOf(
            BtnVariant.OUTLINE to (ctx.strKey("dsh_settings_cancel") to {}),
            BtnVariant.PRIMARY to (okLabel to { onConfirm() }),
        ),
    )

    /** 自绘开关：on=轨道 #7AAAFF+白滑块；off=轨道 #43454A+滑块 #ADB2B8（§1.4）。 */
    fun dshSwitch(ctx: Context, contentDescription: String): DshSwitch =
        DshSwitch(ctx).apply { this.contentDescription = contentDescription }

    /** 状态圆点：6dp，绿（在线/已授权）/ 灰（离线/未授权）。 */
    fun stateDot(ctx: Context, online: Boolean): View = StateDotView(ctx).apply {
        setColor(if (online) OK else MUTED)
    }

    /** 深链/系统栏统一 inset：顶状态栏 + 底手势条留白。 */
    fun applySystemBarInsets(view: View, topPadExtraDp: Int = 0, bottomPadExtraDp: Int = 0) {
        ViewCompatInsets(view, topPadExtraDp, bottomPadExtraDp)
    }
}

private fun ViewCompatInsets(view: View, topExtraDp: Int, bottomExtraDp: Int) {
    // t71：无 androidx 依赖（classpath-combined.jar 不含 androidx），直接用平台 WindowInsets。
    view.setOnApplyWindowInsetsListener { v, insets ->
        val top = insets.systemWindowInsetTop + DshUi.dp(v.context, topExtraDp)
        val bottom = insets.systemWindowInsetBottom + DshUi.dp(v.context, bottomExtraDp)
        v.setPadding(
            v.getPaddingLeft(), top,
            v.getPaddingRight(), bottom,
        )
        insets
    }
}

internal class MarginLayoutParams(ctx: Context) : LinearLayout.LayoutParams(
    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
) {
    init {
        val dm = ctx.resources.displayMetrics
        leftMargin = (16 * dm.density).toInt()
        rightMargin = (16 * dm.density).toInt()
    }
}

/** 自绘 Material 风格开关（无 Material 依赖；t71 §1.4）。 */
internal class DshSwitch(context: Context) : View(context) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var checked = false
    private var onChanged: ((Boolean) -> Unit)? = null
    private var thumbX = 0f

    init {
        trackPaint.style = Paint.Style.FILL
        thumbPaint.style = Paint.Style.FILL
        isClickable = true
        isFocusable = true
        val h = DshUi.dp(context, 32)
        val w = DshUi.dp(context, 52)
        layoutParams = ViewGroup.LayoutParams(w, h)
    }

    fun setOnCheckedChangeListener(l: ((Boolean) -> Unit)?) { onChanged = l }

    fun setChecked(c: Boolean, notify: Boolean = true) {
        if (checked == c) return
        checked = c
        if (notify) onChanged?.invoke(c)
        resetThumbPos()
        invalidate()
    }

    fun isChecked(): Boolean = checked

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = suggestedMinimumWidth.coerceAtLeast(DshUi.dp(context, 52))
        val h = DshUi.dp(context, 32)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        val track = DshUi.rounded(context, if (checked) DshUi.SWITCH_ON else DshUi.SWITCH_OFF_TRACK, 16)
        track.setBounds(0, 0, width, h.toInt())
        track.draw(canvas)
        val thumbD = DshUi.dp(context, 24).toFloat()
        val pad = DshUi.dp(context, 4).toFloat()
        val target = if (checked) width - thumbD - pad else pad
        if (thumbX == 0f) thumbX = target
        thumbPaint.color = if (checked) 0xFFFFFFFF.toInt() else DshUi.SWITCH_OFF_THUMB
        canvas.drawCircle(thumbX + thumbD / 2, h / 2, thumbD / 2, thumbPaint)
    }

    private fun resetThumbPos() {
        thumbX = (if (checked) width - DshUi.dp(context, 24) - DshUi.dp(context, 4) else DshUi.dp(context, 4)).toFloat()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        resetThumbPos()
    }

    override fun performClick(): Boolean {
        super.performClick()
        checked = !checked
        resetThumbPos()
        invalidate()
        onChanged?.invoke(checked)
        return true
    }
}

/** 6dp 状态圆点（绿=在线/已授权，灰=离线/未授权）。 */
internal class StateDotView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var color = DshUi.MUTED

    fun setColor(c: Int) {
        color = c
        invalidate()
    }

    init {
        val d = DshUi.dp(context, 8)
        layoutParams = LinearLayout.LayoutParams(d, d)
    }

    override fun onDraw(canvas: Canvas) {
        paint.color = color
        canvas.drawCircle(width / 2f, height / 2f, width / 2f, paint)
    }
}
