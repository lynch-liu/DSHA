package com.dsh.shell

import java.io.File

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
        writeFile(File(src, "profiles/dsh-mobile/cordis.patch.yml"), "patch: $patchVersion\n")
        writeFile(File(src, "profiles/dsh-mobile/package.json"), "{\"name\":\"dsh-mobile\"}\n")
        writeFile(File(src, "profiles/dsh-mobile/cordis.yml"), "profile: template\n")
        writeFile(File(src, "profiles/dsh-mobile/.credentials.yaml"), "DEEPSEEK_API_KEY=sk-fake-template\n")
        writeFile(File(src, "sessions/log.txt"), "session data\n")
        writeFile(File(src, "README.md"), "# dsh home template\n")
        writeFile(File(src, "logs/engine.log"), "engine log\n")
        writeFile(File(src, "engine-stdout.log"), "stdout\n")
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
        seedProfilePatchOverwrites()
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
        check("fresh: patch copied", readIfExists(File(home, "profiles/dsh-mobile/cordis.patch.yml")) == "patch: v1\n")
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
        check("idempotent: patch unchanged", patch.readText() == "patch: v1\n")
        check("idempotent: zero copy (mtime untouched)", patch.lastModified() == before, "mtime moved")
    }

    /**
     * t74 核心验收：已装机设备（home 已迁移、清单已落）再吃 APK 内新 patch。
     * 模拟：首装 v1 -> 载荷更新（新 APK engine 树 patch=v2）-> 再同步。
     * （README.md 供 copyFailureNoManifest 隔离失败路径用）
     */
    private fun installedDeviceGetsNewPatch() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test03")
        makePayload(engineDir, "v1")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        val home = File(filesDir, "dsh-home")
        check("installed: v1 landed first", readIfExists(File(home, "profiles/dsh-mobile/cordis.patch.yml")) == "patch: v1\n")
        // 载荷更新：新 APK 的 engine 树 patch=v2（同 sha16 目录名仅示意）
        makePayload(engineDir, "v2")
        writeFile(File(engineDir, "files/dsh-home/profiles/dsh-mobile/package.json"), "{\"name\":\"dsh-mobile\",\"updated\":true}\n")
        EngineInstaller.syncHomeTemplate(filesDir, engineDir)
        check("installed: NEW patch v2 landed (t74 acceptance)",
            readIfExists(File(home, "profiles/dsh-mobile/cordis.patch.yml")) == "patch: v2\n",
            readIfExists(File(home, "profiles/dsh-mobile/cordis.patch.yml")).toString())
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
        check("homeDir: first run full copy (patch v1)", readIfExists(File(home, "profiles/dsh-mobile/cordis.patch.yml")) == "patch: v1\n")
        check("homeDir: first run manifest written", File(home, ".home-sync").isFile)
        // 迁移后 boot：载荷更新（新 APK engine 树 = files/engine 内容更新）-> 增量同步口径
        writeFile(File(filesDir, "engine/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml"), "patch: v2\n")
        EngineInstaller.homeDir(filesDir)
        check("homeDir: post-migration boot syncs NEW patch v2 (t74 acceptance)",
            readIfExists(File(home, "profiles/dsh-mobile/cordis.patch.yml")) == "patch: v2\n")
        check("homeDir: migrated flag still present", File(home, ".home-migrated").isFile)
    }

    /** seedProfilePatch：profile patch 层独立幂等重播种（ensure/install 每装后调用）。 */
    private fun seedProfilePatchOverwrites() {
        val filesDir = tempDir()
        val engineDir = File(filesDir, "engine-test09")
        makePayload(engineDir, "v1")
        writeFile(File(filesDir, "dsh-home/profiles/dsh-mobile/cordis.patch.yml"), "stale-user-patch\n")
        EngineInstaller.seedProfilePatch(filesDir, engineDir)
        check("seed: patch seeded from payload (overwrite)",
            readIfExists(File(filesDir, "dsh-home/profiles/dsh-mobile/cordis.patch.yml")) == "patch: v1\n")
        // 载荷更新后重播种
        makePayload(engineDir, "v2")
        EngineInstaller.seedProfilePatch(filesDir, engineDir)
        check("seed: re-seeded with v2 after payload update",
            readIfExists(File(filesDir, "dsh-home/profiles/dsh-mobile/cordis.patch.yml")) == "patch: v2\n")
    }

    private fun tempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "dsh-homesync-${System.nanoTime()}").apply { mkdirs() }
}