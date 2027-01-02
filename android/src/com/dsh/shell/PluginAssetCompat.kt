package com.dsh.shell

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import org.json.JSONObject
import java.io.File
import android.util.Log

/**
 * 插件资产兼容层（FR-COMPAT-1，M4）——桌面式安装假设的插件在移动端加载失败时，
 * 壳层在 WebView 请求层自动纠正。
 *
 * 背景：部分插件按桌面 dsh 安装环境构建，产物里资产引用是裸根相对路径
 * （`/<pkg>/assets/xxx.webp`、`<pkg>/fonts/xxx.woff2`，见 dsh-claude-style v0.24.0），
 * 而现行 dsh web 的插件资产路由只有 `/plugins/<pkg>/assets/…`（且经 package.json
 * `exports` 的 `"./assets/…"` 自引用解析）——两类形态都 404，表现为图片/字体/动画加载不出来。
 * [MainActivity] 的 WebViewClient.shouldInterceptRequest 在子资源请求上调用本层：
 * 命中「包名 + 资产子目录 + 文件」形态且物理文件存在时，直接从 profile/engine 的
 * node_modules 读盘回造响应（正确 MIME），其余请求原样放行。
 *
 * 设计口径（用户 m00234）：
 * - **不修插件文件**——补丁打在插件外面，插件更新/新装后无需任何操作即生效；
 * - **通用**——不针对具体插件，任何插件出现同类问题（裸根相对资产引用 / 缺
 *   `"./assets/…"` export）都会被请求期检测与自动修正；
 * - **可观测**——[scan] 产出兼容清单（缺 export 的包 + 产物含裸根相对引用的包），
 *   供诊断页与 R-12「手机已实测」标签机制消费。
 *
 * 桌面/移动差异防范表（本层覆盖项）：
 * - G1 裸根相对资产 URL `/<pkg>/assets/...` → 请求期别名（本层）；
 * - G2 CSS url() 包相对引用 `<pkg>/fonts/...`（相对文档解析为根绝对）→ 同上；
 * - G3 package.json exports 缺 `"./assets/…"`（require.resolve 自引用解析失败）→
 *   本层绕过引擎路由直接读盘，不依赖 exports；
 * - G4 WebView 字体策略 → 本层回造 `font/woff2` 正确 MIME；
 * - G5 文档 base 挂载位置差异 → 别名判定只看 pathname，与文档 base 无关；
 * - G6 合法的 `/plugins/...` 资产 URL → 不匹配本层形态，原样放行（引擎路由服务）。
 */
object PluginAssetCompat {
    private const val TAG = "DSH-COMPAT"

    /** 桌面式布局的常见资产子目录（插件把资产放包根下这些目录）。 */
    private val ASSET_SEGMENTS = setOf(
        "assets", "fonts", "images", "static", "icons", "media", "skins", "img",
    )

    /** 可服务的资产扩展名：dsh 资产路由白名单 + css/js（chunk 兜底）。 */
    private val SERVEABLE = setOf(
        "svg", "png", "webp", "jpg", "jpeg", "gif", "woff2", "woff", "ttf", "otf", "css", "js",
    )

    private val MIME = mapOf(
        "svg" to "image/svg+xml",
        "png" to "image/png",
        "webp" to "image/webp",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "woff2" to "font/woff2",
        "woff" to "font/woff",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "css" to "text/css; charset=utf-8",
        "js" to "text/javascript; charset=utf-8",
    )

    /** `/<pkg>/<segment>/<file>`（裸根相对）与 `@scope/name/<segment>/<file>` 形态。 */
    private val REQUEST_RE = Regex("""^/?((?:@[^/]+/)?[^/]+)/([^/]+)/([^/]+)$""")

    /** 检测：插件产物里的裸根相对资产引用（`/<pkg>/assets/...` 或 `<pkg>/fonts/...`）。 */
    private fun bareRefRe(pkg: String): Regex =
        Regex("""${Regex.escape(pkg)}/(?:${ASSET_SEGMENTS.joinToString("|")})/[^"')\\s]+""")

    /** 兼容条目：哪个包、哪类问题。 */
    data class CompatEntry(val pkg: String, val missingAssetsExport: Boolean, val bareRootRefs: List<String>)

    /** 兼容清单快照（诊断页/R-12 标签消费）。 */
    data class CompatReport(val entries: List<CompatEntry>, val scannedAtMs: Long)

    @Volatile
    private var report: CompatReport? = null

    /** profile node_modules（用户安装/更新的插件落点）优先，引擎树 node_modules 兜底。 */
    private fun moduleRoots(filesDir: File): List<File> = listOf(
        File(filesDir, "dsh-home/profiles/dsh-mobile/node_modules"),
        File(filesDir, "engine/node_modules"),
    ).filter { it.isDirectory }

    /**
     * 请求期拦截（[MainActivity.shouldInterceptRequest] 调用）。
     * 仅接管：loopback 主机 + 资产形态路径 + 扩展名白名单 + 物理文件存在 + 规范化后仍在
     * node_modules 内（防穿越）。其余一律 null（放行给 WebView/引擎）。
     */
    fun intercept(request: WebResourceRequest, filesDir: File): WebResourceResponse? {
        val url = request.url ?: return null
        val host = url.host ?: return null
        if (host != "127.0.0.1" && host != "localhost" && host != "::1" && host != "[::1]") return null
        val path = url.path ?: return null
        val m = REQUEST_RE.matchEntire(path.removeSuffix("/")) ?: return null
        val (rawPkg, segment, file) = m.destructured
        if (segment !in ASSET_SEGMENTS) return null
        val ext = file.substringAfterLast('.', "").lowercase()
        if (ext !in SERVEABLE) return null
        val pkg = rawPkg.removePrefix("/")
        val roots = moduleRoots(filesDir)
        if (roots.isEmpty()) return null
        val candidates = roots.flatMap { root ->
            val pkgDir = File(root, pkg)
            if (!pkgDir.isDirectory) return@flatMap emptyList()
            listOf(File(pkgDir, "lib/$segment/$file"), File(pkgDir, "$segment/$file"))
        }
        val target = candidates.firstOrNull { it.isFile }
        // mascot 兜底（t5，用户真机验收）：桌面产物把资产 Brotli 压缩成 `<file>.br`
        // 随包发布，原始文件在移动端缺失时——仅当物理存在才走 .br 形态，
        // 响应头 Content-Encoding: br 由 WebView 解压（桌面 dsh 同口径）。
        val brTarget = if (target == null) {
            candidates.map { File(it.parentFile, it.name + ".br") }.firstOrNull { it.isFile }
        } else null
        val served = target ?: brTarget ?: return null
        // 防路径穿越：规范化后必须仍在某个 node_modules 根内
        val norm = runCatching { served.canonicalFile }.getOrNull() ?: return null
        if (roots.none { runCatching { norm.path.startsWith(it.canonicalFile.path) }.getOrDefault(false) }) return null
        val bytes = runCatching { served.readBytes() }.getOrNull() ?: return null
        val headers = hashMapOf(
            "Content-Type" to (MIME[ext] ?: "application/octet-stream"),
            "Cache-Control" to "no-store",
            "X-DSH-Compat" to (if (brTarget != null) "plugin-asset-brotli" else "plugin-asset-alias"),
        )
        if (brTarget != null) headers["Content-Encoding"] = "br"
        Log.i(TAG, "asset compat: serve $pkg/$segment/$file (${bytes.size} B, ${MIME[ext]}, ${if (brTarget != null) "brotli" else "raw"})")
        return WebResourceResponse(
            MIME[ext] ?: "application/octet-stream",
            null,
            200,
            "OK",
            headers,
            bytes.inputStream(),
        )
    }

    /**
     * t83：皮肤插件「账号身份桥」的版本漂移兼容重写（仍不改插件文件，请求期生效，插件更新后自动重评）。
     *
     * dsh-claude-style 0.24.0 / 0.25.0 在 `wM/pM` 身份桥里对 `remote.$stream` 帧解包多了一层：
     * 流帧 `frame.value` 是 `AccountUpdate { type, state }`（上游 0.4.0-rc.1 ui-settings-account 读 `frame.value.state`），
     * 插件却把 `frame.value` 直接当 `AccountView { status, attempt }` 传给状态回调，于是永远判为未登录，
     * 既不调 `getProfile`，头像/昵称就停在插件回退值（桌面探针用户名 u0_a217）。插件更新若仍带此形态，
     * 本重写照常命中；修好后特征消失则自动零命中放行。
     */
    private val ACCOUNT_FRAME_UNWRAP_RE = Regex(
        """([A-Za-z_$][\w$]*)\(([A-Za-z_$][\w$]*)\.value\.value\),typeof \2\.value\.accept=="function"""",
    )

    /** 纯函数便于单测：把 `fn(x.value.value)` 改成 `fn(x.value.value&&x.value.value.state||x.value.value)`。 */
    fun rewriteAccountFrameUnwrap(body: String): Pair<String, Int> {
        var hits = 0
        val out = ACCOUNT_FRAME_UNWRAP_RE.replace(body) { m ->
            hits++
            val fn = m.groupValues[1]
            val v = m.groupValues[2]
            "$fn($v.value.value&&$v.value.value.state||$v.value.value),typeof $v.value.accept==\"function\""
        }
        return out to hits
    }

    /**
     * 对引擎的插件聚合脚本请求 `/plugins/??pkg/client.js,…&rev=…` 做请求期重写。
     * 仅接管 loopback + 聚合路径 + 含 dsh-claude-style 主包的请求；自取原响应后按特征替换，
     * 未命中特征（插件已修）或任何异常一律返回 null 放行浏览器原生加载。
     */
    fun interceptBundle(request: WebResourceRequest, filesDir: File): WebResourceResponse? {
        val url = request.url ?: return null
        val host = url.host ?: return null
        if (host != "127.0.0.1" && host != "localhost" && host != "::1" && host != "[::1]") return null
        val raw = url.toString()
        if (!raw.contains("/plugins/??")) return null
        if (!raw.contains("dsh-claude-style/client.js")) return null
        var conn: java.net.HttpURLConnection? = null
        try {
            val c = (java.net.URL(raw).openConnection() as java.net.HttpURLConnection).also { conn = it }
            c.connectTimeout = 5000
            c.readTimeout = 15000
            val cookie = runCatching { android.webkit.CookieManager.getInstance().getCookie(raw) }.getOrNull()
            if (!cookie.isNullOrEmpty()) c.setRequestProperty("Cookie", cookie)
            val code = c.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "bundle compat: engine returned $code for plugin bundle")
                return null
            }
            val original = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            val (patched, hits) = rewriteAccountFrameUnwrap(original)
            if (hits == 0) return null
            Log.i(TAG, "bundle compat: rewrote $hits account-stream unwrap(s) in ${original.length} B bundle (request-time, plugin files untouched)")
            val headers = hashMapOf(
                "Content-Type" to "text/javascript; charset=utf-8",
                "Cache-Control" to "no-store",
                "X-DSH-Compat" to "account-stream-frame-unwrap",
            )
            return WebResourceResponse("text/javascript", "utf-8", 200, "OK", headers, patched.byteInputStream(Charsets.UTF_8))
        } catch (e: Exception) {
            Log.w(TAG, "bundle compat failed: ${e.javaClass.simpleName}: ${e.message}")
            return null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    /**
     * 扫描插件清单（缺 `"./assets/…"` export 的包 + 产物含裸根相对资产引用的包）。
     * 幂等且便宜（只读 package.json 与 lib/client.js）；[intercept] 在清单缺失时惰性触发，
     * 应用 resume / 引擎就绪时可显式重扫（插件新装/更新后刷新清单）。
     */
    fun scan(filesDir: File): CompatReport {
        val entries = mutableListOf<CompatEntry>()
        for (root in moduleRoots(filesDir)) {
            root.listFiles()?.filter { it.isDirectory }?.forEach { pkgDir ->
                val pj = File(pkgDir, "package.json")
                if (!pj.isFile) return@forEach
                val name = runCatching {
                    JSONObject(pj.readText()).optString("name").takeIf { it.isNotEmpty() }
                }.getOrNull() ?: pkgDir.name
                val exportsOk = runCatching {
                    JSONObject(pj.readText()).optJSONObject("exports")?.has("./assets/*") == true
                }.getOrDefault(false)
                val clientJs = File(pkgDir, "lib/client.js")
                val bareRefs = if (clientJs.isFile) {
                    runCatching { bareRefRe(name).findAll(clientJs.readText()).map { it.value }.toList() }
                        .getOrDefault(emptyList())
                } else emptyList()
                if (!exportsOk || bareRefs.isNotEmpty()) {
                    entries += CompatEntry(name, !exportsOk, bareRefs.distinct())
                }
            }
        }
        val rep = CompatReport(entries.sortedBy { it.pkg }, System.currentTimeMillis())
        report = rep
        if (entries.isNotEmpty()) {
            Log.i(TAG, "compat scan: ${entries.size} plugin(s) need asset compat: " +
                entries.joinToString { "${it.pkg}${if (it.missingAssetsExport) " (missing ./assets/* export)" else ""}" })
        }
        return rep
    }

    /** 最近一次扫描结果（诊断页消费；未扫描过为 null）。 */
    fun currentReport(): CompatReport? = report
}
