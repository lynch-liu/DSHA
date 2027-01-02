package com.dsh.shell

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream

/**
 * 内置配置文件查看与编辑器（响应引擎侧 android/host/open_file 控制通知）。
 * 安全边界：仅允许打开应用私有 filesDir 或外部公共存储内的常规文件，单文件上限 2 MB。
 */
class ConfigViewerActivity : Activity() {
    companion object {
        const val EXTRA_FILE_PATH = "file_path"
        private const val MAX_FILE_BYTES = 2 * 1024 * 1024L
    }

    private var targetFile: File? = null
    private lateinit var editor: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AppContext.get() == null) AppContext.set(applicationContext)

        val rawPath = intent?.getStringExtra(EXTRA_FILE_PATH)?.trim().orEmpty()
        val resolved = resolveAllowedFile(rawPath)
        if (resolved == null) {
            Toast.makeText(this, strKey("dsh_config_viewer_invalid"), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        if (resolved.length() > MAX_FILE_BYTES) {
            Toast.makeText(this, strKey("dsh_config_viewer_too_large"), Toast.LENGTH_LONG).show()
            finish()
            return
        }
        targetFile = resolved
        val initialText = runCatching { resolved.readText(Charsets.UTF_8) }.getOrElse {
            Toast.makeText(this, "${strKey("dsh_config_viewer_invalid")}: ${it.message}", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(DshUi.BG)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        val padH = DshUi.dp(this, 16)

        // 顶栏：返回 + 文件名 + 保存
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, DshUi.dp(this@ConfigViewerActivity, 10), padH, DshUi.dp(this@ConfigViewerActivity, 6))
            addView(DshUi.button(
                this@ConfigViewerActivity, strKey("dsh_settings_back_arrow"), DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.SM,
            ) { finish() })
            addView(DshUi.pageTitle(this@ConfigViewerActivity, resolved.name).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = DshUi.dp(this@ConfigViewerActivity, 10)
                    marginEnd = DshUi.dp(this@ConfigViewerActivity, 10)
                }
            })
            addView(DshUi.button(
                this@ConfigViewerActivity, strKey("dsh_config_viewer_save"), DshUi.BtnVariant.PRIMARY, DshUi.BtnSize.SM,
            ) { saveCurrent() })
        }
        outer.addView(header)

        // 路径说明 + 复制路径 / 分享按钮
        val metaCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, 0, padH, DshUi.dp(this@ConfigViewerActivity, 8))
            addView(DshUi.caption(this@ConfigViewerActivity, resolved.absolutePath, DshUi.TEXT3).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.START
            })
            val actions = LinearLayout(this@ConfigViewerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, DshUi.dp(this@ConfigViewerActivity, 8), 0, 0)
                addView(DshUi.button(
                    this@ConfigViewerActivity, strKey("dsh_config_viewer_copy_path"), DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.SM,
                ) {
                    val cm = getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("path", resolved.absolutePath))
                    Toast.makeText(this@ConfigViewerActivity, strKey("dsh_config_viewer_copied"), Toast.LENGTH_SHORT).show()
                })
                val shareBtn = DshUi.button(
                    this@ConfigViewerActivity, strKey("dsh_config_viewer_share"), DshUi.BtnVariant.OUTLINE, DshUi.BtnSize.SM,
                ) {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, resolved.name)
                        putExtra(Intent.EXTRA_TEXT, editor.text.toString())
                    }
                    startActivity(Intent.createChooser(shareIntent, resolved.name))
                }.apply {
                    (layoutParams as? LinearLayout.LayoutParams)?.marginStart = DshUi.dp(this@ConfigViewerActivity, 8)
                }
                addView(shareBtn)
            }
            addView(actions)
        }
        outer.addView(metaCol)

        // 可滚动等宽编辑器
        editor = EditText(this).apply {
            setText(initialText)
            setTextColor(DshUi.TEXT)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            background = null
            setHorizontallyScrolling(true)
            isSingleLine = false
            setPadding(DshUi.dp(this@ConfigViewerActivity, 14), DshUi.dp(this@ConfigViewerActivity, 12), DshUi.dp(this@ConfigViewerActivity, 14), DshUi.dp(this@ConfigViewerActivity, 12))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val hScroll = HorizontalScrollView(this).apply {
            isFillViewport = true
            addView(editor)
        }
        val vScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = true
            background = DshUi.rounded(this@ConfigViewerActivity, DshUi.SURFACE_ALT, 12, DshUi.BORDER_MID)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            ).apply {
                leftMargin = padH; rightMargin = padH; bottomMargin = DshUi.dp(this@ConfigViewerActivity, 12)
            }
            addView(hScroll)
        }
        outer.addView(vScroll)

        setContentView(outer)
        DshUi.applySystemBarInsets(outer, topPadExtraDp = 4, bottomPadExtraDp = 12)
        outer.requestApplyInsets()
    }

    private fun resolveAllowedFile(rawPath: String): File? {
        if (rawPath.isBlank()) return null
        val file = runCatching { File(rawPath).canonicalFile }.getOrNull() ?: return null
        if (!file.isFile) return null
        val allowedRoots = listOfNotNull(
            runCatching { filesDir.canonicalFile }.getOrNull(),
            runCatching { Environment.getExternalStorageDirectory().canonicalFile }.getOrNull(),
        )
        val ok = allowedRoots.any { root ->
            val rp = root.path.trimEnd(File.separatorChar) + File.separator
            file.path.startsWith(rp) || file.path == root.path
        }
        return if (ok) file else null
    }

    private fun saveCurrent() {
        val file = targetFile ?: return
        val content = editor.text.toString().toByteArray(Charsets.UTF_8)
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            FileOutputStream(tmp).use { it.write(content); it.fd.sync() }
            if (!tmp.renameTo(file)) {
                FileOutputStream(file).use { it.write(content); it.fd.sync() }
                tmp.delete()
            }
        }.onSuccess {
            Toast.makeText(this, strKey("dsh_config_viewer_saved"), Toast.LENGTH_SHORT).show()
        }.onFailure { e ->
            Toast.makeText(this, "${strKey("dsh_config_viewer_invalid")}: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
