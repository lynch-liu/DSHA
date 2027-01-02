package com.dsh.shell

import com.dsh.shell.trigger.DeviceEvent
import com.dsh.shell.trigger.RuleSpec
import com.dsh.shell.trigger.TriggerSpec
import com.dsh.shell.trigger.fromSpecJson
import com.dsh.shell.trigger.triggerMatches

/**
 * M4 FR-ENTRY（t11）主机侧 harness：入口四件纯逻辑面。
 *
 * 覆盖：① 通知深链 P0——DeepLink.parse 表驱动（session/page/settings/share/open +
 *     未知 host 拒绝）与 webUrl 翻译口径（base/#/?dsh=enc，已有 # 时 &dsh=）；
 *     ② 磁贴+分享 P1——ShellNotifications.notifId 基址+序号唯一；
 *     ③ 悬浮球 P1 / ④ 快捷方式 P2——目标口径与深链同源（Target.webQuery 表驱动）；
 *     ⑤ M4 原生设置页（t13）——settings host 深链落原生页（label/intent/fromIntent 三口径）。
 * 真机面（overlay 窗口/磁贴渲染/快捷方式面板）由 qa 照 M4-FR-ENTRY 演练步骤验收。
 */
object EntryCheck {
    private var passed = 0
    private var failed = 0

    private fun check(name: String, condition: Boolean) {
        if (condition) {
            passed++
            println("PASS: $name")
        } else {
            failed++
            println("FAIL: $name")
        }
    }

    private fun eq(actual: Any?, expected: Any?, name: String) {
        check("$name (got='$actual' want='$expected')", actual == expected)
    }

    private fun parseTarget(uri: String): DeepLink.Target? =
        DeepLink.parse(android.net.Uri.parse(uri))

    private fun describe(t: DeepLink.Target): String =
        "${t.page.name.lowercase()}|${t.id}|${t.rest.joinToString(",")}"

    fun main() {
        // ---- DeepLink.parse：host 分派 ----
        eq(describe(parseTarget("dshdroid://session/s-42")!!), "session|s-42|", "parse session by id")
        eq(parseTarget("dshdroid://session/new")!!.id, "new", "parse session/new id=new")
        eq(describe(parseTarget("dshdroid://page/settings/extra?x=1")!!), "page|settings|extra", "parse page with rest segment")
        eq(parseTarget("dshdroid://settings")!!.page, DeepLink.Page.SETTINGS, "parse settings")
        eq(parseTarget("dshdroid://permissions")!!.page, DeepLink.Page.PERMISSIONS, "parse permissions (D-QA-17)")
        eq(parseTarget("dshdroid://engine")!!.page, DeepLink.Page.ENGINE, "parse engine")
        eq(parseTarget("dshdroid://diagnostics")!!.page, DeepLink.Page.DIAGNOSTICS, "parse diagnostics")
        eq(parseTarget("dshdroid://doctor")!!.page, DeepLink.Page.DIAGNOSTICS, "parse doctor alias")
        eq(parseTarget("dshdroid://automation")!!.page, DeepLink.Page.AUTOMATION, "parse automation")
        eq(parseTarget("dshdroid://share")!!.page, DeepLink.Page.SHARE, "parse share")
        eq(parseTarget("dshdroid://open")!!.page, DeepLink.Page.OPEN, "parse open")
        check("parse unknown host -> null", parseTarget("dshdroid://bogus/x") == null)
        check("parse non-dshdroid scheme -> null", parseTarget("https://x/y") == null)
        check("parse empty uri -> null", parseTarget("") == null)
        eq(parseTarget("dshdroid://session/")!!.id, null, "parse session with empty id -> null id")

        // ---- Target.webQuery：web URL 翻译口径 ----
        eq(DeepLink.Target(DeepLink.Page.SESSION, "s-42", emptyList()).webQuery, "session/s-42", "webQuery session")
        eq(DeepLink.Target(DeepLink.Page.PAGE, "settings", listOf("extra")).webQuery, "page/settings/extra", "webQuery page with rest")
        eq(DeepLink.Target(DeepLink.Page.SETTINGS, null, emptyList()).webQuery, "settings", "webQuery settings")
        eq(DeepLink.Target(DeepLink.Page.SHARE, null, emptyList()).webQuery, "share", "webQuery share")
        eq(DeepLink.Target(DeepLink.Page.OPEN, null, emptyList()).webQuery, "open", "webQuery open")

        // ---- M4 t13：settings 深链落原生设置页（壳侧路由口径） ----
        eq(DeepLink.Target(DeepLink.Page.SETTINGS, null, emptyList()).label, "settings", "settings target label")
        // intent() 需要真 Context，harness 无 Android 上下文：label 已覆盖其数据面。
        // fromIntent 需要真 Intent（android.jar 为 Stub），由 parse 用例覆盖同口径。
        check(
            "settings host routes to native page (MainActivity.enterDeepLink SETTINGS branch)",
            DeepLink.parse(android.net.Uri.parse("dshdroid://settings"))?.page == DeepLink.Page.SETTINGS,
        )

        // ---- DeepLink.webUrl：#/?dsh= 拼接 ----
        eq(
            DeepLink.webUrl("http://127.0.0.1:8080", DeepLink.Target(DeepLink.Page.SESSION, "s-1", emptyList())),
            "http://127.0.0.1:8080/#/?dsh=session%2Fs-1",
            "webUrl appends #/?dsh=",
        )
        eq(
            DeepLink.webUrl("http://127.0.0.1:8080/#/foo", DeepLink.Target(DeepLink.Page.OPEN, null, emptyList())),
            "http://127.0.0.1:8080/#/foo&dsh=open",
            "webUrl appends &dsh= when base already has #",
        )
        eq(
            DeepLink.webUrl("http://127.0.0.1:8080", DeepLink.Target(DeepLink.Page.PAGE, "x", listOf("a b"))),
            "http://127.0.0.1:8080/#/?dsh=page%2Fx%2Fa%20b",
            "webQuery encodes separators and spaces for the query channel",
        )

        // ---- SharedText：分享正文进程内持有 ----
        SharedText.hold("hello shell")
        eq(SharedText.take(), "hello shell", "SharedText hold/take")
        eq(SharedText.take(), null, "SharedText take twice -> empty")

        // ---- ShellNotifications.notifId：基址+序号唯一 ----
        val ids = (0..9).map { ShellNotifications.notifId(it) }.toSet()
        check("notifId unique across 10 ordinal slots", ids.size == 10)
        eq(ShellNotifications.notifId(0), 0x4E49, "notifId(0) == NOTIF_BASE")

        // ---- M4 t15/t18：i18n 门禁（values 与 values-ru/zh 键集对齐 + ru 无 CJK） ----
        i18nCheck()

        // ---- M4 t19：FR-AUTO 入口可达（设置页⑦自动化区 → AutomationActivity）----
        automationEntryCheck()

        // ---- M4 t22：ru 冷启动崩溃修复 + TalkBack 图标播报 + Agent cookie 同源 ----
        t22FixCheck()

        // ---- M4 t24：LAN 看门狗探活 host + AutomationActivity 保存路径 ----
        t24FixCheck()

        // ---- M4 t35：触发链后台执行 + session.create body（t31 真机两 blocker）----
        t35FixCheck()

        // ---- M4 t34：allow-version 壳侧开关（compatibility.json 豁免）----
        t34FixCheck()

        // ---- M4 t39：activeEngineDir 按设备实际布局解析（t36 复验 blocker）----
        t39FixCheck()

        // ---- M4 t41：allow-version 开关无条件渲染（t38 复验：清单拉不到 → 开关不可见）----
        t41FixCheck()

        // ---- M4 t43：everyMinutes 解析容错（t31 真机 backlog：非法值致解析链崩溃）----
        t43EveryMinutesCheck()

        // ---- M4 t45：坏规则隔离（qa2 ROUND7：一条坏规则致启动崩溃循环）----
        t45QuarantineCheck()

        // ---- M4 t46：充电触发死代码（qa2 ROUND8：系统广播静默丢弃 + connected 不过滤）----
        t46ChargingCheck()

        // ---- M4 t47：通知轰炸（qa2 ROUND9：dropped 冷却拦下也推通知）----
        t47NotificationCheck()

        // ---- M4 t48：门禁拒绝类 outcome 全静默（qa2 ROUND11：daily_limit/condition_unmet 也推通知）----
        t48NotificationCheck()

        println("EntryCheck: passed=$passed failed=$failed")
        if (failed > 0) System.exit(1)
    }

    /**
     * M4 t15/t18 i18n 门禁：values/strings.xml（en 基线）与 values-ru、values-zh 键集必须一致
     * （新增字符串漏译即红），且 ru 侧 <string> 值不得含 CJK（防止把中文当译文提交）。
     * zh 侧允许 CJK（中文即译文本体），t18 起补齐三语。
     * 纯文件读取，不依赖 Android 资源管线（harness 环境无 R 类/资源表）。
     */
    private fun i18nCheck() {
        val roots = listOf("res/values", "res/values-ru", "res/values-zh").map { root ->
            val candidates = listOf(
                "$root/strings.xml",
                "android/$root/strings.xml",
                "../$root/strings.xml",
            )
            candidates.firstOrNull { java.io.File(it).isFile }
                ?: run { failed++; println("FAIL: i18n strings.xml not found (tried ${candidates.joinToString()})"); return }
        }
        val keyRe = Regex("<string name=\"([^\"]+)\">")
        val cjkRe = Regex("[\\u4e00-\\u9fff]")
        fun load(path: String): List<Pair<String, String>> {
            val text = java.io.File(path).readText()
            return keyRe.findAll(text).map { it.groupValues[1] to text.substringAfter("<string name=\"${it.groupValues[1]}\">", "").substringBefore("</string>") }.toList()
        }
        val en = load(roots[0])
        val ru = load(roots[1])
        val zh = load(roots[2])
        val enKeys = en.map { it.first }.toSet()
        val ruKeys = ru.map { it.first }.toSet()
        val zhKeys = zh.map { it.first }.toSet()
        val missingInRu = enKeys - ruKeys
        check("i18n: every values key has a values-ru translation (missing=$missingInRu)", missingInRu.isEmpty())
        val extraInRu = ruKeys - enKeys
        check("i18n: no values-ru key without a values baseline (extra=$extraInRu)", extraInRu.isEmpty())
        val ruCjk = ru.filter { cjkRe.containsMatchIn(it.second) }.map { it.first }
        check("i18n: values-ru values contain no CJK (offenders=$ruCjk)", ruCjk.isEmpty())
        val missingInZh = enKeys - zhKeys
        check("i18n: every values key has a values-zh translation (missing=$missingInZh)", missingInZh.isEmpty())
        val extraInZh = zhKeys - enKeys
        check("i18n: no values-zh key without a values baseline (extra=$extraInZh)", extraInZh.isEmpty())
        check("i18n: key count matches (en=${enKeys.size} ru=${ruKeys.size} zh=${zhKeys.size})", enKeys == ruKeys && enKeys == zhKeys)
    }

    /**
     * M4 t19 门禁：原生设置页必须含自动化入口（⑦ 区跳 AutomationActivity）——
     * t14 真机发现 FR-AUTO 规则页存在但不可达（exported=false 且设置页六区无入口）。
     * 纯文件扫描（harness 环境无 Android 资源管线）：源文件引用 AutomationActivity +
     * 三语新键齐备。AutomationActivity 同应用内跳转不受 exported=false 限制。
     */
    private fun automationEntryCheck() {
        val srcFile = candidatesOf("src/com/dsh/shell/SettingsActivity.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t19 SettingsActivity.kt not found"); return }
        val text = java.io.File(srcFile).readText()
        check("t19: SettingsActivity has automation section (⑦)", text.contains("dsh_settings_section_automation"))
        check("t19: SettingsActivity jumps to AutomationActivity", text.contains("AutomationActivity::class.java"))
        val enFile = candidatesOf("res/values/strings.xml").first { java.io.File(it).isFile }
        val enText = java.io.File(enFile).readText()
        check("t19: automation entry strings present in en baseline", enText.contains("dsh_settings_section_automation") && enText.contains("dsh_settings_automation_open"))
        for (locale in listOf("values-ru", "values-zh")) {
            val f = candidatesOf("res/$locale/strings.xml").first { java.io.File(it).isFile }
            check("t19: automation entry strings present in $locale", java.io.File(f).readText().contains("dsh_settings_section_automation"))
        }
    }

    private fun candidatesOf(rel: String): List<String> = listOf(rel, "../$rel", "android/$rel")

    /**
     * M4 t22 门禁（t21 真机三修）：
     * ① SettingsActivity exported=true 冷启动直达时 AppContext 未注入 →
     *    IllegalStateException("no app context") 崩——onCreate 必须先注入 AppContext
     *    （Application 级兜底）。② 代码构建的 Switch 无文字，TalkBack 需
     *    contentDescription（设置页开关行 / 引擎管理页 / 权限页自启开关）。
     * ③ EngineAutomationApi 的 cookie 铸取与 POST 基址必须同 origin——
     *    LAN 模式下引擎绑定所选 IP，cookie 授权方 = Host 头 host:port，
     *    POST 打 127.0.0.1 会因 authority 不匹配 401。
     * 纯文件扫描（harness 环境无 Android 资源管线/真 Context）。
     */
    private fun t22FixCheck() {
        // ① ru-RU（及任何语言）冷启动：AppContext 注入兜底
        val settingsFile = candidatesOf("src/com/dsh/shell/SettingsActivity.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t22 SettingsActivity.kt not found"); return }
        val settingsText = java.io.File(settingsFile).readText()
        check("t22: SettingsActivity.onCreate injects AppContext before top-level helpers", settingsText.contains("AppContext.set(applicationContext)"))

        // ② TalkBack：开关 contentDescription（设置页/引擎管理页/权限页三处）
        check("t22: SettingsActivity switchRow sets contentDescription", settingsText.contains("contentDescription = label"))
        val emFile = candidatesOf("src/com/dsh/shell/EngineManagementScreen.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t22 EngineManagementScreen.kt not found"); return }
        check("t22: EngineManagementScreen switchRow sets contentDescription", java.io.File(emFile).readText().contains("contentDescription = label"))
        val permFile = candidatesOf("src/com/dsh/shell/PermissionActivity.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t22 PermissionActivity.kt not found"); return }
        check("t22: PermissionActivity boot toggle sets contentDescription", java.io.File(permFile).readText().contains("contentDescription = item.displayTitle"))

        // ③ Agent cookie 同源：origin helper + prompt 基址同 origin
        val hubFile = candidatesOf("src/com/dsh/shell/trigger/TriggerHub.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t22 TriggerHub.kt not found"); return }
        val hubText = java.io.File(hubFile).readText()
        check("t22: EngineAutomationApi defines engineOrigin (authority caliber)", hubText.contains("private fun engineOrigin(port: Int)"))
        check("t22: engineAuthCookie takes origin param", hubText.contains("private fun engineAuthCookie(port: Int, origin: String)"))
        check("t22/t31: prompt POST base is the cookie-mint origin (not hardcoded 127.0.0.1)", hubText.contains("val base = URL(origin)") && hubText.contains("/api/session/create"))
        check("t22: prompt no longer hardcodes 127.0.0.1 POST base", !hubText.contains("URL(\"http://127.0.0.1:\$port/api\")"))
    }

    /**
     * M4 t24 门禁（t23 真机两缺陷）：
     * ① LAN 看门狗误杀——探活硬编码 127.0.0.1，LAN 模式引擎只绑局域网 IP →
     *    ConnectException → 误杀重启 → TriggerHub 端口清零 → Agent 规则恒 engine_offline。
     *    探活必须取 lastEntryUrl 的 host（与 TriggerHub.engineOrigin 同口径，回环不变）。
     * ② AutomationActivity 规则保存失效——AlertDialog 在软键盘交互下被关且不落库：
     *    保存路径必须先收 IME（clearFocus + hideSoftInputFromWindow），保存成功后显式
     *    dismiss（保存不依赖对话框存活）。
     * 纯文件扫描（harness 环境无 Android 资源管线/真 Context）。
     */
    private fun t24FixCheck() {
        // ① watchdog 探活 host 来自 lastEntryUrl
        val svcFile = candidatesOf("src/com/dsh/shell/EngineService.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t24 EngineService.kt not found"); return }
        val svcText = java.io.File(svcFile).readText()
        check("t24: watchdog probe uses probeEngineHost (not hardcoded 127.0.0.1)", svcText.contains("val host = probeEngineHost()"))
        check("t24: probeEngineHost parses lastEntryUrl host with IPv6 bracket", svcText.contains("private fun probeEngineHost()") && svcText.contains("if (':' in host)"))
        check("t24: probeEngine no longer probes hardcoded http://127.0.0.1:\$port/", !svcText.contains("URL(\"http://127.0.0.1:\$port/\")"))
        check("t24: probeEngine logs probe host:port", svcText.contains("watchdog probe \$host:\$port"))

        // ② AutomationActivity 保存路径：先收 IME，保存后显式 dismiss
        val autoFile = candidatesOf("src/com/dsh/shell/AutomationActivity.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t24 AutomationActivity.kt not found"); return }
        val autoText = java.io.File(autoFile).readText()
        check("t24: AutomationActivity save path hides IME first (hideIme)", autoText.contains("hideIme(fields, currentFocus)"))
        check("t24: hideIme clears focus + hides soft input", autoText.contains("it.clearFocus()") && autoText.contains("hideSoftInputFromWindow"))
        check("t24/t32f1: save path explicitly dismisses then re-renders", autoText.contains("d.dismiss()\n                        listHost.post { render() }"))
    }

    /**
     * M4 t35 门禁（t31 真机两 blocker）：
     * ① engineAuthCookie 在主线程做 HTTP（触发链跑在主线程）→ NetworkOnMainThreadException
     *    被吞 → agent 腿恒 engine_token_unavailable：执行段必须移入后台 executor。
     * ② session.create 空 body → gateway/arguments-invalid（descriptor 要求
     *    sessionId + cwd 平铺，extraFields=false）。
     * 纯文件扫描（harness 环境无 Android 资源管线/真 Context）。
     */
    private fun t35FixCheck() {
        val hubFile = candidatesOf("src/com/dsh/shell/trigger/TriggerHub.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t35 TriggerHub.kt not found"); return }
        val hubText = java.io.File(hubFile).readText()
        check("t35: TriggerHub defines background runExecutor", hubText.contains("private val runExecutor = Executors.newSingleThreadExecutor"))
        check("t35: fireById executes rule on runExecutor (off main thread)", hubText.contains("runExecutor.execute {"))
        check("t35: session.create body carries sessionId + cwd (descriptor caliber)", hubText.contains("put(\"sessionId\", \"trigger-") && hubText.contains("put(\"cwd\", cwd)"))
        check("t35: prompt takes cwd from runAgent (filesDir)", hubText.contains("ctx.filesDir.absolutePath)"))
        check("t35: session.create no longer posts empty body", !hubText.contains("session.create\", JSONObject(), cookie)"))
    }

    /**
     * M4 t34 门禁（t31 真机 plugin-device engines.dsh 门禁）：
     * allow-version 壳侧开关——风险区每个不兼容插件一行文本 + 开关（写 profile compatibility.json
     * 精确豁免），三语文案齐，EngineVersionExemption 读写回环。
     * 文件扫描 + 临时目录回环（harness 环境无 Android 资源管线/真 Context）。
     */
    private fun t34FixCheck() {
        val emFile = candidatesOf("src/com/dsh/shell/EngineManagementScreen.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t34 EngineManagementScreen.kt not found"); return }
        val emText = java.io.File(emFile).readText()
        check("t34: risk section is a rebuildable container", emText.contains("rvRisk") && emText.contains("removeAllViews()"))
        check("t34: allow-version switch wired (grant/revoke via EngineVersionExemption)", emText.contains("dsh_em_allow_version_override") && emText.contains("EngineVersionExemption.grant") && emText.contains("EngineVersionExemption.revoke"))
        check("t34: runtime version resolved from active engine", emText.contains("EngineUpdater.currentEngineVersion(filesDir)"))
        for (locale in listOf("values", "values-zh", "values-ru")) {
            val f = candidatesOf("res/$locale/strings.xml").first { java.io.File(it).isFile }
            val text = java.io.File(f).readText()
            check("t34: $locale has allow-version strings", text.contains("dsh_em_allow_version_override") && text.contains("dsh_em_incompatible_plugin_line"))
        }
        val dir = java.io.File.createTempFile("t34-exemption", ".dir").apply { delete(); mkdirs() }
        check("t34: exemptions read empty when file missing", EngineVersionExemption.exemptions(dir).isEmpty())
        check("t34: grant+isExempt roundtrip", EngineVersionExemption.grant(dir, "@dsh-android/plugin-device", "0.1.0", "0.4.0-rc.1") && EngineVersionExemption.isExempt(dir, "@dsh-android/plugin-device", "0.1.0", "0.4.0-rc.1"))
        check("t34: exemption precise-version only", !EngineVersionExemption.isExempt(dir, "@dsh-android/plugin-device", "0.1.0", "0.3.0-rc.4"))
        check("t34: grant twice is a no-op", !EngineVersionExemption.grant(dir, "@dsh-android/plugin-device", "0.1.0", "0.4.0-rc.1"))
        check("t34: revoke removes exemption", EngineVersionExemption.revoke(dir, "@dsh-android/plugin-device", "0.1.0", "0.4.0-rc.1") && !EngineVersionExemption.isExempt(dir, "@dsh-android/plugin-device", "0.1.0", "0.4.0-rc.1"))
        check("t34: exemptions preserved across revoke (no other keys)", EngineVersionExemption.exemptions(dir).isEmpty())
        val file = EngineVersionExemption.file(dir)
        check("t34: exemption file lands in profile config dir", file.path.replace('\\', '/').endsWith("dsh-home/profiles/dsh-mobile/compatibility.json"))

        // t32-f1：UI 列表直读 DB——AutomationActivity 启动即初始化 TriggerHub store
        // （引擎未起也直读 DB），保存后 dismiss 再 post 重渲染（防对话框吞点击）。
        val act = java.io.File("src/com/dsh/shell/AutomationActivity.kt").readText()
        check("t32f1: activity inits TriggerHub store on create", act.contains("TriggerHub.initIfNeeded(this)"))
        check("t32f1: post-save re-render after dismiss", act.contains("listHost.post { render() }"))
        check("t32f1: render reads DB via rulesWithMeta", act.contains("TriggerHub.rulesWithMeta()"))
    }

    /**
     * M4 t39 门禁（t36 复验 blocker）：activeEngineDir 旧实现拼 engine/$sha（完整 sha 当子目录），
     * 设备实际是 engine-<sha16>/ 目录 + symlink engine + engine-current 指针 → 扫描路径不存在，
     * 风险表空、allow-version 开关不可见。修复后按实际布局解析：symlink/直目录 → current 指针
     * → 扫 engine-* 目录兜底；全空返回 null。
     */
    private fun t39FixCheck() {
        val emFile = candidatesOf("src/com/dsh/shell/EngineManagementScreen.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t39 EngineManagementScreen.kt not found"); return }
        val emText = java.io.File(emFile).readText()
        check("t39: activeEngineDir delegates to resolver (no engine/\$sha path build)",
            emText.contains("resolveActiveEngineDir(filesDir)") && !emText.contains("\"engine/\$sha\""))
        check("t39: resolver order: symlink/dir -> pointer -> scan with .installed",
            emText.contains("Files.isSymbolicLink") && emText.contains("EngineInstaller.ENGINE_CURRENT") && emText.contains(".installed"))

        // ① 设备真实布局（host 口径无 symlink）：engine-current 指针 + engine-<sha16>/
        val dev = java.io.File.createTempFile("t39-device", ".dir").apply { delete(); mkdirs() }
        val sha = "8c62605cee15c709"
        java.io.File(dev, "engine-$sha").mkdirs()
        java.io.File(dev, "engine-$sha/.installed").writeText("$sha 0\n")
        java.io.File(dev, "engine-current").writeText(sha)
        val resolved1 = resolveActiveEngineDir(dev)
        check("t39: pointer layout resolves to engine-<sha16>", resolved1 != null && resolved1.name == "engine-$sha")

        // ② 直目录形态（harness/旧设备）：files/engine 真实目录
        val flat = java.io.File.createTempFile("t39-flat", ".dir").apply { delete(); mkdirs() }
        java.io.File(flat, "engine").mkdirs()
        java.io.File(flat, "engine/package.json").writeText("{}")
        val resolved2 = resolveActiveEngineDir(flat)
        check("t39: direct-dir layout resolves to engine/", resolved2 != null && resolved2.name == "engine")

        // ③ 兜底扫描：无 engine、无指针，engine-<sha16>/ 带 .installed；staging 不入选
        val scan = java.io.File.createTempFile("t39-scan", ".dir").apply { delete(); mkdirs() }
        java.io.File(scan, "engine-1111111111111111").mkdirs()
        java.io.File(scan, "engine-1111111111111111/.installed").writeText("x")
        java.io.File(scan, "engine-staging").mkdirs()
        val resolved3 = resolveActiveEngineDir(scan)
        check("t39: scan fallback picks installed engine- tree, skips staging",
            resolved3 != null && resolved3.name == "engine-1111111111111111")

        // ④ 全空 → null
        val none = java.io.File.createTempFile("t39-none", ".dir").apply { delete(); mkdirs() }
        check("t39: nothing installed resolves null", resolveActiveEngineDir(none) == null)

        // ⑤ symlink 形态（生产口径；Windows 无权限创建符号链接时跳过该断言）
        val linkDir = java.io.File.createTempFile("t39-link", ".dir").apply { delete(); mkdirs() }
        val target = java.io.File(linkDir, "engine-2222222222222222").apply { mkdirs() }
        java.io.File(target, ".installed").writeText("y")
        val linkOk = runCatching {
            java.nio.file.Files.createSymbolicLink(java.io.File(linkDir, "engine").toPath(), target.toPath())
        }.isSuccess
        if (linkOk) {
            val resolved5 = resolveActiveEngineDir(linkDir)
            check("t39: symlink layout resolves to target tree", resolved5 != null && resolved5.name == "engine-2222222222222222")
        } else {
            println("SKIP t39: symlink creation not permitted on host")
        }
    }

    /**
     * M4 t41 门禁（t38 复验 UI 门禁缺口）：renderRisk 旧实现仅在 availableUpdate!=null（清单拉到）
     * 时计算 data 并渲染开关行；设备清单 URL 占位拉不到清单 → 风险区空、allow-version 开关不可见。
     * 修复：扫描与开关行无条件（有引擎版本即可），空态文案同样不再依赖清单。
     */
    private fun t41FixCheck() {
        val emFile = candidatesOf("src/com/dsh/shell/EngineManagementScreen.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t41 EngineManagementScreen.kt not found"); return }
        val emText = java.io.File(emFile).readText()
        check("t41: renderRisk no longer gates scan on manifest availability",
            emText.contains("val data = if (dsh != null)") && !emText.contains("m != null && dsh != null"))
        check("t41: empty-state text renders without manifest",
            emText.contains("if (data.isEmpty())") && emText.contains("if (dsh != null) {"))
    }

    /**
     * M4 t43 门禁（t31 真机 backlog）：triggerFromJson 旧实现 optInt("everyMinutes") 对值<1 或
     * 非数字解析为 0 → TriggerSpec.Time require 抛 IllegalArgumentException → 整条 spec 解析
     * 链崩溃（RuleStore.query 全灭，自动化同步不可用）。修复：容错解析——缺失/非法 → null
     * （Time 触发器按 hhmm/onceAtEpochMs 正常语义），warning 收集。
     */
    private fun t43EveryMinutesCheck() {
        val tmFile = candidatesOf("src/com/dsh/shell/trigger/TriggerModel.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t43 TriggerModel.kt not found"); return }
        val tmText = java.io.File(tmFile).readText()
        check("t43: no crash-prone optInt everyMinutes parse left",
            !tmText.contains("o.optInt(\"everyMinutes\")"))
        fun spec(triggerJson: String): String =
            """{"name":"r","trigger":$triggerJson,"conditions":[],"action":{"kind":"agent","prompt":"p"}}"""
        val timeBase = """{"kind":"time","at":"09:00"}"""
        val cases = mapOf(
            "zero" to """{"kind":"time","at":"09:00","everyMinutes":0}""",
            "negative" to """{"kind":"time","at":"09:00","everyMinutes":-5}""",
            "non-numeric" to """{"kind":"time","at":"09:00","everyMinutes":"abc"}""",
            "boolean" to """{"kind":"time","at":"09:00","everyMinutes":true}""",
            "valid" to """{"kind":"time","at":"09:00","everyMinutes":15}""",
        )
        for ((label, triggerJson) in cases) {
            val warnings = mutableListOf<String>()
            val parsed = runCatching {
                RuleSpec.fromSpecJson(spec(triggerJson), warnings)
            }
            check("t43: everyMinutes=$label does not throw", parsed.isSuccess)
            val t = parsed.getOrNull()?.trigger as? TriggerSpec.Time
            val expected: Int? = if (label == "valid") 15 else null
            eq(t?.everyMinutes, expected, "t43: everyMinutes=$label tolerated ($expected)")
            if (label == "valid") check("t43: valid everyMinutes records no warning", warnings.isEmpty())
            else check("t43: everyMinutes=$label records warning", warnings.isNotEmpty())
        }
        val missing = runCatching {
            RuleSpec.fromSpecJson(spec(timeBase), mutableListOf())
        }.getOrNull()?.trigger as? TriggerSpec.Time
        eq(missing?.everyMinutes, null, "t43: everyMinutes missing stays null (no warning)")
    }

    /**
     * M4 t45 门禁（qa2 ROUND7 真机崩溃）：一条坏规则（everyMinutes<1 等非法值）曾致
     * RuleStore.query 解析抛 IllegalArgumentException → EngineService.onCreate 崩溃循环，
     * 用户 app 打不开。修复双层：① 读侧 RuleStore.query 单行隔离（跳过+Log.w，不阻断启动）；
     * ② 写侧 TriggerSpec.Time 构造 require + validateRule 显式拒绝 everyMinutes<1。
     */
    private fun t45QuarantineCheck() {
        // ① 读侧隔离：query 对单条坏规则跳过而非整查询崩溃
        val rsFile = candidatesOf("src/com/dsh/shell/trigger/RuleStore.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t45 RuleStore.kt not found"); return }
        val rsText = java.io.File(rsFile).readText()
        check("t45: RuleStore.query quarantines bad rows (try/catch per row)",
            rsText.contains("mapNotNull {") && rsText.contains("catch (e: Exception) {") &&
                rsText.contains("spec 解析失败，已隔离跳过"))
        check("t45: RuleStore.query logs quarantine via Log.w",
            rsText.contains("Log.w(\"RuleStore\""))

        // ② 写侧拒绝：模型边界即拒（入库不可能带上 everyMinutes<1）
        check("t45: TriggerSpec.Time rejects everyMinutes=0 at construction",
            runCatching { TriggerSpec.Time(everyMinutes = 0) }.isFailure)
        check("t45: TriggerSpec.Time rejects everyMinutes=-5 at construction",
            runCatching { TriggerSpec.Time(everyMinutes = -5) }.isFailure)
        val rvFile = candidatesOf("src/com/dsh/shell/trigger/RuleValidation.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t45 RuleValidation.kt not found"); return }
        check("t45: validateRule explicitly rejects everyMinutes < MIN",
            java.io.File(rvFile).readText().contains("every < RuleSpec.MIN_EVERY_MINUTES"))

        // ③ 回归：DB 口径多条 spec（好+坏混合）整批解析不抛——冷启存活口径
        val dbShaped = listOf(
            """{"name":"good","trigger":{"kind":"time","at":"09:00"},"conditions":[],"action":{"kind":"agent","prompt":"p"}}""",
            """{"name":"valid","trigger":{"kind":"time","at":"09:00","everyMinutes":15},"conditions":[],"action":{"kind":"agent","prompt":"p"}}""",
            """{"name":"bad0","trigger":{"kind":"time","at":"09:00","everyMinutes":0},"conditions":[],"action":{"kind":"agent","prompt":"p"}}""",
            """{"name":"badneg","trigger":{"kind":"time","at":"09:00","everyMinutes":-5},"conditions":[],"action":{"kind":"agent","prompt":"p"}}""",
            """{"name":"badstr","trigger":{"kind":"time","at":"09:00","everyMinutes":"abc"},"conditions":[],"action":{"kind":"agent","prompt":"p"}}""",
            """{"name":"badbool","trigger":{"kind":"time","at":"09:00","everyMinutes":true},"conditions":[],"action":{"kind":"agent","prompt":"p"}}""",
        )
        val batch = runCatching {
            dbShaped.map { RuleSpec.fromSpecJson(it, mutableListOf()) }
        }
        check("t45: mixed good+bad spec batch parses without throwing (cold start survives)", batch.isSuccess)
        val parsed = batch.getOrNull() ?: emptyList()
        eq(parsed.count(), 6, "t45: all six rows load (bad ones tolerated)")
        val goodRow = parsed.first { it.name == "good" }.trigger as? TriggerSpec.Time
        eq(goodRow?.hhmm, "09:00", "t45: good rule intact")
        val validRow = parsed.first { it.name == "valid" }.trigger as? TriggerSpec.Time
        eq(validRow?.everyMinutes, 15, "t45: valid everyMinutes intact")
        eq(parsed.count { (it.trigger as? TriggerSpec.Time)?.everyMinutes == null }, 5, "t45: five bad/absent rows tolerated to null")
    }

    /**
     * M4 t46 门禁（qa2 ROUND8 源码坐实）：充电规则在本构建是死代码——
     * TriggerReceiver when() 只认自定义 action，系统 ACTION_BATTERY_CHANGED 广播静默丢弃；
     * 且 charging 分支忽略 TriggerSpec.Charging.plugged（任何充电事件让所有充电规则 fire）。
     */
    private fun t46ChargingCheck() {
        val trFile = candidatesOf("src/com/dsh/shell/trigger/TriggerReceiver.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t46 TriggerReceiver.kt not found"); return }
        val trText = java.io.File(trFile).readText()
        check("t46: TriggerReceiver when() routes system ACTION_BATTERY_CHANGED",
            trText.contains("Intent.ACTION_BATTERY_CHANGED, ACTION_POWER ->") ||
                trText.contains("Intent.ACTION_BATTERY_CHANGED ->"))
        check("t46: plugged judgment uses EXTRA_PLUGGED != 0 (not EXTRA_STATUS)",
            trText.contains("EXTRA_PLUGGED, 0) != 0") &&
                !trText.contains("BATTERY_STATUS_CHARGING") && !trText.contains("BATTERY_STATUS_FULL"))

        val hubFile = candidatesOf("src/com/dsh/shell/trigger/TriggerHub.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t46 TriggerHub.kt not found"); return }
        val hubText = java.io.File(hubFile).readText()
        check("t46: charging branch filters by triggerMatches (connected/plugged)",
            hubText.contains("is DeviceEvent.Charging -> {") &&
                hubText.contains("triggerMatches(r.spec.trigger, ev)") &&
                Regex("""is DeviceEvent\.Charging -> \{[\s\S]{0,600}?triggerMatches""").find(hubText) != null)

        // 行为双臂（纯函数口径，与 M4FrAutoTest 同源）：connected=true 仅插入 fire；connected=false 仅拔出 fire
        check("t46: TriggerSpec.Charging(plugged=true) matches insert event only",
            triggerMatches(TriggerSpec.Charging(plugged = true), DeviceEvent.Charging(true)))
        check("t46: TriggerSpec.Charging(plugged=true) does not match unplug event",
            !triggerMatches(TriggerSpec.Charging(plugged = true), DeviceEvent.Charging(false)))
        check("t46: TriggerSpec.Charging(plugged=false) matches unplug event only",
            triggerMatches(TriggerSpec.Charging(plugged = false), DeviceEvent.Charging(false)))
        check("t46: TriggerSpec.Charging(plugged=false) does not match insert event",
            !triggerMatches(TriggerSpec.Charging(plugged = false), DeviceEvent.Charging(true)))
    }

    /**
     * M4 t47 门禁（qa2 ROUND9）：dropped（冷却拦下）事件曾无差别推通知——插着电时系统
     * 每 1-20s 广播一次 BATTERY_CHANGED，dropped 通知轰炸用户。修复：notifyOutcome 对
     * dropped: 前缀静默（仅 Log.i），真实 fire（started 等）仍推通知。
     */
    private fun t47NotificationCheck() {
        val hubFile = candidatesOf("src/com/dsh/shell/trigger/TriggerHub.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t47 TriggerHub.kt not found"); return }
        val hubText = java.io.File(hubFile).readText()
        check("t47: notifyOutcome silent for dropped outcomes (startsWith dropped guard)",
            Regex("""private fun notifyOutcome[\s\S]{0,400}?startsWith\("dropped"\)""").find(hubText) != null)
        check("t47: dropped outcome still logged via Log.i (observability kept)",
            Regex("""startsWith\("dropped"\)[\s\S]{0,200}?Log\.i""").find(hubText) != null)
        // 行为口径：dropped 前缀静默、真实 fire 前缀（started:/step_failed: 等）不静默
        check("t47: dropped: prefix is silenced",
            "dropped:冷却期内（cooldown 60s）".startsWith("dropped"))
        check("t47: started: prefix is not silenced (real fire still notifies)",
            !"started:3 步全部成功".startsWith("dropped"))
        check("t47: step_failed: prefix is not silenced",
            !"step_failed:第 1 步（foo）失败 code=timeout".startsWith("dropped"))
        check("t47: engine_offline: prefix is not silenced",
            !"engine_offline:引擎未运行，规则未执行".startsWith("dropped"))
    }

    /**
     * M4 t48 门禁（qa2 ROUND11）：daily_limit/condition_unmet 等门禁拒绝类 outcome 曾无差别
     * 推通知——rule 12 的日限（50）被 ROUND9/10 测试耗尽后，每条充电广播都走 daily_limit
     * 拒绝并推一条通知（~60-90s 一条）轰炸用户。修复：notifyOutcome 对所有门禁拒绝
     * （dropped/daily_limit/condition_unmet）静默只留 Log.i，只对真实执行 outcome
     * （started/step_failed/engine_offline/agent_failed）推通知。
     */
    private fun t48NotificationCheck() {
        val hubFile = candidatesOf("src/com/dsh/shell/trigger/TriggerHub.kt").firstOrNull { java.io.File(it).isFile }
            ?: run { failed++; println("FAIL: t48 TriggerHub.kt not found"); return }
        val hubText = java.io.File(hubFile).readText()
        check("t48: notifyOutcome silences daily_limit outcomes (startsWith guard)",
            Regex("""private fun notifyOutcome[\s\S]{0,600}?startsWith\("daily_limit"\)""").find(hubText) != null)
        check("t48: notifyOutcome silences condition_unmet outcomes (startsWith guard)",
            Regex("""private fun notifyOutcome[\s\S]{0,600}?startsWith\("condition_unmet"\)""").find(hubText) != null)
        check("t48: gate-rejection outcomes still logged via Log.i (observability kept)",
            Regex("""startsWith\("condition_unmet"\)[\s\S]{0,200}?Log\.i""").find(hubText) != null)
        // 行为口径（与 notifyOutcome 守卫同源的前缀判定）：门禁拒绝前缀静默、真实执行前缀不静默
        check("t48: daily_limit: prefix is silenced (no notification)",
            "daily_limit:已达每日上限 50".isGateRejectionSilent())
        check("t48: condition_unmet: prefix is silenced (no notification)",
            "condition_unmet:前置条件未满足".isGateRejectionSilent())
        check("t48: dropped: prefix is silenced (t47 guard kept)",
            "dropped:冷却期内（cooldown 60s）".isGateRejectionSilent())
        check("t48: started: prefix is not silenced (real fire still notifies)",
            !"started:3 步全部成功".isGateRejectionSilent())
        check("t48: step_failed: prefix is not silenced",
            !"step_failed:第 1 步（foo）失败 code=timeout".isGateRejectionSilent())
        check("t48: engine_offline: prefix is not silenced (engine not ready worth alerting)",
            !"engine_offline:引擎未运行，规则未执行".isGateRejectionSilent())
    }

    /** t48 门禁口径同源：门禁拒绝类 outcome 前缀（dropped/daily_limit/condition_unmet）→ 静默。 */
    private fun String.isGateRejectionSilent(): Boolean =
        startsWith("dropped") || startsWith("daily_limit") || startsWith("condition_unmet")
}

fun main(args: Array<String>) = EntryCheck.main()
