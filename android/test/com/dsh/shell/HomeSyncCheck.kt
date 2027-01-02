package com.dsh.shell

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * t74/t8：home 层增量同步 JVM 自检（EngineInstaller.syncHomeTemplate / homeDir /
 * seedProfilePatch）。核心验收：已装机设备（.home-migrated 已落）也吃到 APK 内
 * 新增/更新的 home 层 patch——首启一次性迁移口径下该场景静默失败（t71 根因）。
 *
 * 覆盖：首装全量拷贝、幂等重跑零拷贝、载荷更新增量回灌、skip 口径保护用户数据、
 * 外部漂移自愈、payload 删减不回删、单文件拷贝失败不写清单、homeDir 首启迁移+清单。
 */
object HomeSyncCheck {
    private var passed = 0
    private var failed = 0

    private fun check(name: String, cond: Boolean, detail: String = "") {
        if (cond) { passed++; println("PASS $name") }
        else { failed++; println("FAIL $name $detail") }
    }

    private fun writeFile(file: File, content: String) {
        file.parentFile?.mkdirs()
        file.writeText(content)
    }

    /** 构造 payload 模板树（files/dsh-home 口径：壳层附加件随载荷分发）。 */
    private fun makePayload(engineDir: File, patchVersion: String) {
        val src = File(engineDir, "files/dsh-home")
        writeFile(File(src, "profiles/dsh-mobile/cordis.patch.yml"), patchFixture(patchVersion))
        writeFile(File(src, "profiles/dsh-mobile/package.json"), "{\"name\":\"dsh-mobile\"}\n")
        writeFile(File(src, "profiles/dsh-mobile/cordis.yml"), "profile: template\n")
        writeFile(File(src, "profiles/dsh-mobile/.credentials.yaml"), "DEEPSEEK_API_KEY=sk-fake-template\n")
        writeFile(File(src, "sessions/log.txt"), "session data\n")
        writeFile(File(src, "README.md"), "# dsh home template\n")
        writeFile(File(src, "logs/engine.log"), "engine log\n")
        writeFile(File(src, "engine-stdout.log"), "stdout\n")
    }

    /** DSH 0.4 合法顶层数组 patch 样本：v1 含基础条目，v2/v-next 模拟新 APK 新增壳层条目。 */
    private fun patchFixture(version: String): String = buildString {
        append("- insert:\n")
        append("  - id: android-device\n")
        append("    name: '@dsh-android/plugin-device'\n")
        append("- id: agent-default-model\n")
        append("  name: '@deepseek-ai/dsh-agent-default-model'\n")
        append("  config:\n")
        append("    provider: deepseek-official\n")
        append("    model: deepseek-flash\n")
        if (version != "v1") {
            append("- insert:\n")
            append("  - id: shell-extra-$version\n")
            append("    name: '@dsh-android/extra-$version'\n")
        }
    }

    private fun readIfExists(file: File): String? =
        file.takeIf { it.isFile }?.readText()

    @JvmStatic
    fun main(args: Array<String>) {
        freshInstallCopiesTemplate()
        idempotentRerunZeroCopy()
        installedDeviceGetsNewPatch()
        skipProtectsUserData()
        externalDriftSelfHeal()
        removedFromPayloadNotDeleted()
        copyFailureNoManifest()
        homeDirFirstRunMigration()
        seedProfilePatchPreservesUserSettingsAndMergesMissing()
        bundledFreshInstallKeepsRuntimeUpdates()
        legacyProfileMigratesToBundledDefaults()
        interruptedBundledSeedPreservesRealModules()
        println("$passed/${(passed + failed)} checks passed, failed=$failed")
        if (failed > 0) System.exit(1)
    }

    /** t74 场景 A：首装（无 .home-sync 清单）全量拷贝 + skip 口径。 */
    private fun freshInstallCopiesTemplate() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test01")
        makePayload(engineDir, "v1")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        val home = File(filesDir, "dsh-home")
        check("fresh: patch copied", readIfExists(File(home, "profiles/dsh-mobile/cordis.patch.yml")) == patchFixture("v1"))
        check("fresh: package.json copied", readIfExists(File(home, "profiles/dsh-mobile/package.json")) == "{\"name\":\"dsh-mobile\"}\n")
        check("fresh: cordis.yml NOT seeded (skip basename)", readIfExists(File(home, "profiles/dsh-mobile/cordis.yml")) == null)
        check("fresh: .credentials.yaml NOT seeded (dotfile skip)", readIfExists(File(home, "profiles/dsh-mobile/.credentials.yaml")) == null)
        check("fresh: sessions/ NOT seeded (skip dir)", readIfExists(File(home, "sessions/log.txt")) == null)
        check("fresh: logs/ NOT seeded (skip dir)", readIfExists(File(home, "logs/engine.log")) == null)
        check("fresh: engine-stdout.log NOT seeded (skip basename)", readIfExists(File(home, "engine-stdout.log")) == null)
        val manifest = File(home, ".home-sync")
        check("fresh: manifest written", manifest.isFile, "manifest missing")
        val text = readIfExists(manifest) ?: ""
        check("fresh: manifest lists patch entry", text.contains("profiles/dsh-mobile/cordis.patch.yml\t"), text.replace("\n", " | "))
        check("fresh: manifest lists skipped file too (audit)", text.contains("profiles/dsh-mobile/cordis.yml\t"))
        check("fresh: root README.md copied", readIfExists(File(home, "README.md")) == "# dsh home template\n")
    }

    /** 幂等重跑：清单全命中，零拷贝（mtime 不动）。 */
    private fun idempotentRerunZeroCopy() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test02")
        makePayload(engineDir, "v1")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        val patch = File(filesDir, "dsh-home/profiles/dsh-mobile/cordis.patch.yml")
        val before = patch.lastModified()
        Thread.sleep(1200)
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        check("idempotent: patch unchanged", patch.readText() == patchFixture("v1"))
        check("idempotent: zero copy (mtime untouched)", patch.lastModified() == before, "mtime moved")
    }

    /**
     * t74 + BUG-PERSIST-1 核心验收：已装机设备再吃 APK 内新 patch——
     * 只追加新壳层条目（v2 的 shell-extra-v2），用户已写入的深色模式/主题/模型原样保留。
     * （README.md 供 copyFailureNoManifest 隔离失败路径用）
     */
    private fun installedDeviceGetsNewPatch() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test03")
        makePayload(engineDir, "v1")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        val home = File(filesDir, "dsh-home")
        val patchFile = File(home, "profiles/dsh-mobile/cordis.patch.yml")
        check("installed: v1 landed first", readIfExists(patchFile) == patchFixture("v1"))
        // 模拟用户在 DSH 0.4 WebUI 里切换深色模式 + deepseek 主题
        patchFile.appendText("- id: ui-theme\n  name: '@deepseek-ai/dsh-client-ui-theme'\n  config:\n    mode: dark\n")
        // 载荷更新：新 APK 的 engine 树 patch=v2（同 sha16 目录名仅示意）
        makePayload(engineDir, "v2")
        writeFile(File(engineDir, "files/dsh-home/profiles/dsh-mobile/package.json"), "{\"name\":\"dsh-mobile\",\"updated\":true}\n")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        val merged = readIfExists(patchFile) ?: ""
        check("installed: NEW patch v2 entry appended (t74 acceptance)",
            merged.contains("@dsh-android/extra-v2"), merged)
        check("installed: user dark mode survives APK patch upgrade (BUG-PERSIST-1)",
            merged.contains("mode: dark"), merged)
        check("installed: changed package.json updated", readIfExists(File(home, "profiles/dsh-mobile/package.json")) == "{\"name\":\"dsh-mobile\",\"updated\":true}\n")
    }

    /** skip 口径：用户数据/运行期拥有文件不被模板回灌覆盖。 */
    private fun skipProtectsUserData() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test04")
        makePayload(engineDir, "v1")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        val home = File(filesDir, "dsh-home")
        // 用户数据：运行期改写过的 cordis.yml / .credentials.yaml / sessions / logs
        writeFile(File(home, "profiles/dsh-mobile/cordis.yml"), "user-edited profile\n")
        writeFile(File(home, "profiles/dsh-mobile/.credentials.yaml"), "DEEPSEEK_API_KEY=sk-user-real-key\n")
        writeFile(File(home, "sessions/log.txt"), "user session\n")
        writeFile(File(home, "logs/engine.log"), "user log\n")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        check("skip: user cordis.yml survives", readIfExists(File(home, "profiles/dsh-mobile/cordis.yml")) == "user-edited profile\n")
        check("skip: user .credentials.yaml survives (never clobbered by template fake key)",
            readIfExists(File(home, "profiles/dsh-mobile/.credentials.yaml")) == "DEEPSEEK_API_KEY=sk-user-real-key\n")
        check("skip: user sessions survives", readIfExists(File(home, "sessions/log.txt")) == "user session\n")
        check("skip: user logs survives", readIfExists(File(home, "logs/engine.log")) == "user log\n")
    }

    /** 外部漂移自愈：非 skip 文件被手改/adb push 后按 payload 哈希回灌。 */
    private fun externalDriftSelfHeal() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test05")
        makePayload(engineDir, "v1")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        val pkg = File(filesDir, "dsh-home/profiles/dsh-mobile/package.json")
        pkg.writeText("{\"tampered\":true}\n")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        check("drift: tampered package.json restored from payload", pkg.readText() == "{\"name\":\"dsh-mobile\"}\n")
    }

    /** payload 删减的文件不回删（DSH_HOME 可能混用户数据）。 */
    private fun removedFromPayloadNotDeleted() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test06")
        makePayload(engineDir, "v1")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        writeFile(File(filesDir, "dsh-home/legacy-user-file.txt"), "user legacy\n")
        File(engineDir, "files/dsh-home/profiles/dsh-mobile/package.json").delete()
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        check("removed: payload-absent home file survives", readIfExists(File(filesDir, "dsh-home/legacy-user-file.txt")) == "user legacy\n")
    }

    /**
     * 单文件拷贝失败（目标父路径被普通文件占用，FileOutputStream 打不开）
     * -> 不写清单，下次 boot 全量重试；其余可写路径照常同步。
     */
    private fun copyFailureNoManifest() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test07")
        makePayload(engineDir, "v1")
        // profiles 被普通文件占用：profiles/** 全部写不进，README.md（根级）可写
        writeFile(File(filesDir, "dsh-home/profiles"), "blocker file\n")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        check("failure: manifest NOT written on copy failure", !File(filesDir, "dsh-home/.home-sync").isFile)
        check("failure: writable root file still synced", readIfExists(File(filesDir, "dsh-home/README.md")) == "# dsh home template\n")
        check("failure: blocker still a file (profiles/* unwritable)", File(filesDir, "dsh-home/profiles").isFile)
    }

    /** homeDir 首启迁移 + 迁移后每次 boot 增量同步（EngineService 每 boot 调用口径）。 */
    private fun homeDirFirstRunMigration() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test08")
        makePayload(engineDir, "v1")
        // files/engine -> engineDir（homeDir 内部按 symlink/canonicalFile 解析）
        File(filesDir, "engine").deleteRecursively()
        engineDir.copyRecursively(File(filesDir, "engine"))
        val home = EngineInstaller.homeDir(filesDir)
        check("homeDir: returns dsh-home", home.name == "dsh-home")
        check("homeDir: migrated flag written", File(home, ".home-migrated").isFile)
        val patchFile = File(home, "profiles/dsh-mobile/cordis.patch.yml")
        check("homeDir: first run full copy (patch v1)", readIfExists(patchFile) == patchFixture("v1"))
        check("homeDir: first run manifest written", File(home, ".home-sync").isFile)
        patchFile.appendText("- id: ui-skin-claude-style\n  name: dsh-claude-style\n  config:\n    brand: deepseek\n")
        // 迁移后 boot：载荷更新（新 APK engine 树 = files/engine 内容更新）-> 增量无损合并口径
        writeFile(File(filesDir, "engine/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml"), patchFixture("v2"))
        EngineInstaller.homeDir(filesDir)
        val after = readIfExists(patchFile) ?: ""
        check("homeDir: post-migration boot appends NEW patch v2 entry (t74 acceptance)",
            after.contains("@dsh-android/extra-v2"), after)
        check("homeDir: post-migration boot preserves user deepseek theme (BUG-PERSIST-1)",
            after.contains("brand: deepseek"), after)
        check("homeDir: migrated flag still present", File(home, ".home-migrated").isFile)
    }

    /** seedProfilePatch：无损合并——保用户设置，补新增壳层条目，不毁未知结构（BUG-PERSIST-1）。 */
    private fun seedProfilePatchPreservesUserSettingsAndMergesMissing() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test09")
        makePayload(engineDir, "v1")
        val dst = File(filesDir, "dsh-home/profiles/dsh-mobile/cordis.patch.yml")
        val userCustom = """
            - id: agent-default-model
              name: '@deepseek-ai/dsh-agent-default-model'
              config:
                provider: my-provider
                model: my-model
            - id: ui-theme
              name: '@deepseek-ai/dsh-client-ui-theme'
              config:
                mode: dark
        """.trimIndent() + "\n"
        writeFile(dst, userCustom)
        EngineInstaller.seedProfilePatch(filesDir, engineDir)
        val afterV1 = readIfExists(dst) ?: ""
        check("seed: missing shell android-device added", afterV1.contains("@dsh-android/plugin-device"), afterV1)
        check("seed: user custom model NOT overwritten", afterV1.contains("my-model") && !afterV1.contains("deepseek-flash"), afterV1)
        check("seed: user dark mode NOT overwritten", afterV1.contains("mode: dark"), afterV1)
        // 载荷更新后重播种：只追加 v2 新条目
        makePayload(engineDir, "v2")
        EngineInstaller.seedProfilePatch(filesDir, engineDir)
        val afterV2 = readIfExists(dst) ?: ""
        check("seed: v2 new entry appended", afterV2.contains("@dsh-android/extra-v2"), afterV2)
        check("seed: user settings still intact after v2", afterV2.contains("my-model") && afterV2.contains("mode: dark"), afterV2)
    }

    /** t82: payload with a real plugin tree bundled into the profile. */
    private fun makeBundledPayload(engineDir: File, patchVersion: String = "v1"): File {
        makePayload(engineDir, patchVersion)
        val profile = File(engineDir, "files/dsh-home/profiles/dsh-mobile")
        writeFile(
            File(profile, "package.json"),
            "{\"name\":\"dsh-mobile\",\"private\":true," +
                "\"dependencies\":{\"dshmarket\":\"1.0.0\",\"@scope/helper\":\"2.0.0\"}," +
                "\"dsh\":{\"profile\":{\"bundles\":[\"base-bundle\",\"dshmarket\",\"@scope/helper\"]}}}\n",
        )
        writeFile(File(profile, "pnpm-lock.yaml"), "lockfileVersion: '9.0'\n")
        writeFile(
            File(profile, "node_modules/dshmarket/package.json"),
            "{\"name\":\"dshmarket\",\"version\":\"1.0.0\"}\n",
        )
        writeFile(
            File(profile, "node_modules/@scope/helper/package.json"),
            "{\"name\":\"@scope/helper\",\"version\":\"2.0.0\"}\n",
        )
        return profile
    }

    private fun bundles(file: File): List<String> {
        val array: JSONArray = JSONObject(file.readText()).getJSONObject("dsh")
            .getJSONObject("profile").getJSONArray("bundles")
        return (0 until array.length()).map { array.getString(it) }
    }

    private fun createDirLink(link: File, target: File): Boolean {
        link.parentFile?.mkdirs()
        return runCatching {
            java.nio.file.Files.createSymbolicLink(link.toPath(), target.toPath())
            java.nio.file.Files.isSymbolicLink(link.toPath())
        }.getOrDefault(false)
    }

    /** t82 首装：真实 node_modules 随模板落盘；之后运行期更新与锁文件不被重播种/同步回退。 */
    private fun bundledFreshInstallKeepsRuntimeUpdates() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test10")
        makeBundledPayload(engineDir)
        File(filesDir, "engine").deleteRecursively()
        engineDir.copyRecursively(File(filesDir, "engine"))
        val home = EngineInstaller.homeDir(filesDir)
        val profile = File(home, "profiles/dsh-mobile")
        val modules = File(profile, "node_modules")
        check("bundled fresh: node_modules is a real directory", modules.isDirectory && !java.nio.file.Files.isSymbolicLink(modules.toPath()))
        check("bundled fresh: plugin dependency copied", File(modules, "@scope/helper/package.json").isFile)
        check("bundled fresh: manifest carries exact defaults",
            JSONObject(File(profile, "package.json").readText()).getJSONObject("dependencies").getString("dshmarket") == "1.0.0")
        check("bundled fresh: preinstall marker written", File(home, ".preinstalled-plugins-v1").isFile)
        val sync = readIfExists(File(home, ".home-sync")) ?: ""
        check("bundled fresh: sync manifest excludes runtime-owned tree",
            !sync.contains("node_modules/") && !sync.contains("profiles/dsh-mobile/package.json\t"), sync.take(240))

        // Runtime pnpm update after first boot: manifest pin, lock and installed code belong to the user.
        val runtimeManifest = "{\"name\":\"dsh-mobile\",\"dependencies\":{\"dshmarket\":\"1.99.0\",\"@scope/helper\":\"2.0.0\"},\"dsh\":{\"profile\":{\"bundles\":[\"base-bundle\",\"dshmarket\",\"@scope/helper\"]}}}\n"
        writeFile(File(profile, "package.json"), runtimeManifest)
        writeFile(File(profile, "pnpm-lock.yaml"), "runtime-updated-lock\n")
        writeFile(File(modules, "dshmarket/package.json"), "{\"name\":\"dshmarket\",\"version\":\"1.99.0\"}\n")
        val canonicalEngine = File(filesDir, "engine").canonicalFile
        EngineInstaller.syncHomeTemplate(filesDir, canonicalEngine)
        EngineInstaller.seedProfilePatch(filesDir, canonicalEngine)
        check("bundled runtime: manifest update survives sync and re-seed", File(profile, "package.json").readText() == runtimeManifest)
        check("bundled runtime: lockfile survives", readIfExists(File(profile, "pnpm-lock.yaml")) == "runtime-updated-lock\n")
        check("bundled runtime: installed plugin code survives",
            JSONObject(File(modules, "dshmarket/package.json").readText()).getString("version") == "1.99.0")
        // A later APK's new shell-owned patch still syncs.
        writeFile(File(canonicalEngine, "files/dsh-home/profiles/dsh-mobile/cordis.patch.yml"), patchFixture("v-next"))
        EngineInstaller.syncHomeTemplate(filesDir, canonicalEngine)
        check("bundled runtime: new payload patch still syncs",
            (readIfExists(File(profile, "cordis.patch.yml")) ?: "").contains("@dsh-android/extra-v-next"))
    }

    /** t82 旧装升级：仅替换旧 node_modules 链接，保留用户 manifest 字段/依赖/bundles，缺省只补一次。 */
    private fun legacyProfileMigratesToBundledDefaults() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test11")
        makeBundledPayload(engineDir)
        val home = File(filesDir, "dsh-home")
        val profile = File(home, "profiles/dsh-mobile")
        writeFile(File(home, ".home-migrated"), "migrated\n")
        val existingManifest = "{\"name\":\"dsh-mobile\",\"private\":true," +
            "\"dependencies\":{\"existing-plugin\":\"7.0.0\"}," +
            "\"dsh\":{\"profile\":{\"bundles\":[\"existing-plugin\"]}},\"userSetting\":42}\n"
        writeFile(File(profile, "package.json"), existingManifest)
        writeFile(File(profile, "cordis.yml"), "user profile\n")
        val oldTarget = File(filesDir, "legacy-engine-node_modules")
        writeFile(File(oldTarget, "legacy-only.txt"), "old tree\n")
        val modules = File(profile, "node_modules")
        val linked = createDirLink(modules, oldTarget)
        EngineInstaller.seedProfilePatch(filesDir, engineDir)
        val migrated = JSONObject(File(profile, "package.json").readText())
        val deps = migrated.getJSONObject("dependencies")
        check("legacy bundled: existing dependency preserved", deps.getString("existing-plugin") == "7.0.0")
        check("legacy bundled: missing defaults added exact", deps.getString("dshmarket") == "1.0.0" && deps.getString("@scope/helper") == "2.0.0")
        check("legacy bundled: unrelated user field preserved", migrated.getInt("userSetting") == 42)
        check("legacy bundled: user bundle kept first, only newly added defaults appended",
            bundles(File(profile, "package.json")) == listOf("existing-plugin", "dshmarket", "@scope/helper"))
        check("legacy bundled: user cordis.yml untouched", readIfExists(File(profile, "cordis.yml")) == "user profile\n")
        check("legacy bundled: real plugin tree now present", File(modules, "dshmarket/package.json").isFile && !java.nio.file.Files.isSymbolicLink(modules.toPath()))
        check("legacy bundled: old engine link target not deleted", File(oldTarget, "legacy-only.txt").isFile)
        if (linked) check("legacy bundled: symlink was replaced", !java.nio.file.Files.isSymbolicLink(modules.toPath())) else println("SKIP legacy bundled symlink creation unsupported on this host")
        check("legacy bundled: marker written", File(home, ".preinstalled-plugins-v1").isFile)
        // Runtime update after migration is never reset by subsequent seed calls.
        writeFile(File(profile, "package.json"), migrated.put("dependencies", deps.put("dshmarket", "1.99.0")).toString())
        EngineInstaller.seedProfilePatch(filesDir, engineDir)
        check("legacy bundled: later seed does not downgrade runtime manifest",
            JSONObject(File(profile, "package.json").readText()).getJSONObject("dependencies").getString("dshmarket") == "1.99.0")
    }

    /** t82 中断恢复：已发布的真实 node_modules 不重拷/不删，幂等补齐 manifest 后落标记。 */
    private fun interruptedBundledSeedPreservesRealModules() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test12")
        val bundled = makeBundledPayload(engineDir)
        val home = File(filesDir, "dsh-home")
        val profile = File(home, "profiles/dsh-mobile")
        File(home, ".home-migrated").apply { parentFile?.mkdirs(); writeText("migrated\n") }
        File(bundled, "node_modules/dshmarket").copyRecursively(File(profile, "node_modules/dshmarket"), overwrite = true)
        writeFile(File(profile, "node_modules/@scope/helper/package.json"), "{\"name\":\"@scope/helper\",\"version\":\"2.0.0\"}\n")
        writeFile(File(profile, "node_modules/local-sentinel.txt"), "do not recopy\n")
        writeFile(File(profile, "package.json"), "{\"name\":\"dsh-mobile\"}\n")
        EngineInstaller.seedProfilePatch(filesDir, engineDir)
        val deps = JSONObject(File(profile, "package.json").readText()).getJSONObject("dependencies")
        check("interrupted bundled: real tree preserved", readIfExists(File(profile, "node_modules/local-sentinel.txt")) == "do not recopy\n")
        check("interrupted bundled: defaults merged", deps.getString("dshmarket") == "1.0.0" && deps.getString("@scope/helper") == "2.0.0")
        check("interrupted bundled: bundles appended", bundles(File(profile, "package.json")) == listOf("dshmarket", "@scope/helper"))
        check("interrupted bundled: marker written after manifest", File(home, ".preinstalled-plugins-v1").isFile)
    }

    private fun tempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "dsh-homesync-${System.nanoTime()}").apply { mkdirs() }
}
