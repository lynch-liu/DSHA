package com.dsh.shell

import java.io.IOException

/**
 * FR-SHK-4 (PRD 6.6) · DeviceShell 统一入口：Shizuku 优先，不可用/未授权时降级 ADB
 * （无线调试自连接），两者皆无抛 [ShellUnavailableException]（触发 Shizuku 卡片，FR-SHK-5）。
 * 移植自 DSH-Android core/platform/DeviceShell.kt（Apache-2.0）。
 */
object DeviceShell {
    /** 通道就绪：Shizuku 或 ADB 任一可用。 */
    val readyFlow: Boolean get() = ShizukuShell.ready() || LocalAdb.state().ready

    /** 当前通道标签："Shizuku" / "ADB" / null（未就绪）。 */
    fun channel(): String? {
        if (ShizukuShell.ready()) return "Shizuku"
        if (LocalAdb.ensureConnected()) return "ADB"
        return null
    }

    /** 执行命令；binder-only 能力经 Shizuku，via= 标签随结果返回。 */
    fun exec(command: String, timeoutMs: Long): ShellResult {
        return when (channel()) {
            "Shizuku" -> ShizukuShell.exec(command, timeoutMs)
            "ADB" -> LocalAdb.exec(command, timeoutMs)
            else -> throw ShellUnavailableException(ShellAccess.state())
        }
    }

    /**
     * M4.1 linker64 穿墙（D-12）：exec `/system/bin/linker64 <binaryPath> <args...>`，args 透传、exit code 回传。
     *
     * 依据：repo/spike/execwall/REPORT.md（2026-12-31）——API35 模拟器 x86_64 + API37 真机 arm64
     * 双验证：targetSdk 36 下 app 私有目录（app_data_file）二进制 execve 被 W^X/execute_no_trans
     * neverallow 挡死（直跑 error=13）；linker64 以自身（system 可执行域）身份 mmap 加载目标
     * 二进制绕墙，exit code 透传（T2 linker64+私有目录动态 = exit=42 全绿）。
     *
     * exec 在壳进程内发起（app 域 exec system 二进制允许），不走 Shizuku/ADB shell 域；
     * 不触碰 nativeLibraryDir 既有出口（libbili_node.so 路径保持不变，D-12 红线）。
     *
     * @param binaryPath 目标动态二进制绝对路径（私有目录内，如 DSH_HOME/bin/xxx）
     * @param args       原样透传给目标二进制
     * @return           目标进程 exit code；exec 失败（IO 异常）返回 -1
     */
    fun execViaLinker64(binaryPath: String, args: List<String>): Int {
        val argv = ArrayList<String>(args.size + 2)
        argv.add("/system/bin/linker64")
        argv.add(binaryPath)
        argv.addAll(args)
        return try {
            // 输出继承壳进程 stdout/stderr（避免管道无人读取导致子进程写满缓冲区阻塞）
            val proc = ProcessBuilder(argv)
                .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start()
            proc.waitFor()
        } catch (e: IOException) {
            System.err.println("DeviceShell.execViaLinker64 failed: $e")
            -1
        }
    }

    /**
     * M4.3 proot 运行时（FORCE_INTERP 路线）：经 /system/bin/linker64 启动 proot 动态形态，
     * proot 以 ptrace 仿真 rootfs 内 guest。argv=[linker64, proot, -0, -r rootfs, --, guest...]。
     * exit code 透传。
     *
     * 依据：repo/spike/proot/build/notes/REPORT.md（M4.2 定案）——FORCE_INTERP 路线在
     * targetSdk 36 / API 37 / arm64 真机验证可行；proot 自带 built-in loader 对动态 guest
     * 在 API 37 SIGSEGV（根因：MAKE_STACK_EXEC 栈布局被 bionic execve 拒绝）。FORCE_INTERP
     * 经真实解释器 execve（argv=[interp, guest argv...]），kernel 在 tracee 主栈构建解释器
     * 栈（API37-safe）。见 enter.c:751 getenv("PROOT_SPIKE_FORCE_INTERP") 判定。
     *
     * 驱动词面（DRIVER-KEYS.md）：proot_launch action → 本方法契约；
     * run-as shell 脚本按同口径构造 argv（参照 execwall execViaLinker64Action）。
     *
     * @param prootBinPath proot 动态形态二进制绝对路径（files/dsh-home/bin/proot_dynamic）
     * @param guestCmd    rootfs 内 guest 命令（如 /bin/argvprinter、/bin/dash）
     * @param args        guest argv 透传（argv[0] 保真；one-slot shift 由 proot FORCE_INTERP 处理）
     * @param env         透传给 guest 的环境变量（ROOTFS-001 s7 env_passthrough 用）
     * @param rootfsDir   rootfs 目录绝对路径（默认 files/dsh-home/rootfs）
     * @param timeoutMs   超时（毫秒）
     * @return            ProotResult（exit_code、guest_output；argv_line 由调用方从 guest_output 解析）
     */
    fun prootLaunch(
        prootBinPath: String,
        guestCmd: String,
        args: List<String> = emptyList(),
        env: Map<String, String> = emptyMap(),
        rootfsDir: String,
        timeoutMs: Long = 30_000,
    ): ProotResult {
        // T3/真机实测：proot 需可写临时目录（PROOT_TMP_DIR），目录不存在即
        // "can't create temporary directory / can't create glue rootfs" 全链失败
        // （2027-01-01 OnePlus 7T Pro 真机调试定案；spike harness 手工 mkdir，
        // 产品侧必须自建 + 显式传 env）。
        val tmpDir = java.io.File(rootfsDir).parentFile?.absoluteFile?.resolve("tmp")
            ?: java.io.File(rootfsDir)
        tmpDir.mkdirs()
        val argv = ArrayList<String>(args.size + 8)
        argv.add("/system/bin/linker64")
        argv.add(prootBinPath)
        argv.add("-0")
        // FORCE_INTERP 动态 bionic guest 的 PT_INTERP=/system/bin/linker64 必须在
        // guest 内可见（解释器绑定，x64 driver 命令口径）；DT_NEEDED（libdl/libc/libm）
        // 由 rootfs 内 system/lib64 供给（x64 rootfs.zip 先例；真机实测 /apex 同路径
        // 绑定无效，2027-01-01 OnePlus 7T Pro）。
        argv.add("-b")
        argv.add("/system/bin/linker64:/system/bin/linker64")
        argv.add("-r")
        argv.add(rootfsDir)
        // 注意：proot（termux fork）不识别 '--' 分隔符（cli.c:389 unknown option）——
        // argv 直接以 guestCmd 收尾（M4.3 t3 实测证据：argvLine 以 guestCmd 收尾才对）。
        argv.add(guestCmd)
        argv.addAll(args)
        return try {
            val pb = ProcessBuilder(argv)
            val envMap = pb.environment()
            envMap.putAll(env)
            envMap["PROOT_TMP_DIR"] = tmpDir.absolutePath
            // FORCE_INTERP：proot_spike build 据此走真实解释器 execve 路线
            envMap["PROOT_SPIKE_FORCE_INTERP"] = "1"
            // 动态 proot_dynamic 依赖同目录 libtalloc.so（DT_NEEDED），必须把 prootBinDir
            // 前置进 LD_LIBRARY_PATH，否则 Android linker64 报 library "libtalloc.so" not found。
            val prootBinDir = java.io.File(prootBinPath).parentFile?.absolutePath
            if (!prootBinDir.isNullOrEmpty()) {
                val curLd = envMap["LD_LIBRARY_PATH"].orEmpty()
                val parts = curLd.split(':').filter { it.isNotEmpty() }
                if (prootBinDir !in parts) {
                    envMap["LD_LIBRARY_PATH"] = if (parts.isEmpty()) prootBinDir else "$prootBinDir:$curLd"
                }
            }
            val proc = pb.start()
            // 捕获 stdout/stderr 避免管道无人读取导致子进程写满缓冲区阻塞
            val stdout = proc.inputStream.bufferedReader().use { it.readText() }
            val stderr = proc.errorStream.bufferedReader().use { it.readText() }
            val exitCode = if (proc.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                proc.exitValue()
            } else {
                proc.destroyForcibly()
                -1
            }
            ProotResult(exitCode, stdout, stderr)
        } catch (e: IOException) {
            System.err.println("DeviceShell.prootLaunch failed: $e")
            ProotResult(-1, "", "")
        }
    }

    // ---- FR-CAP-4 display 操作统一入口（通道选择同 [exec]） ----

    /** am start --display：把活动启动到指定屏。 */
    fun launchOnDisplay(displayId: Int, component: String? = null, extraArgs: String? = null, timeoutMs: Long = 10_000): ShellResult =
        when (channel()) {
            "Shizuku" -> ShizukuShell.launchOnDisplay(displayId, component, extraArgs, timeoutMs)
            "ADB" -> LocalAdb.launchOnDisplay(displayId, component, extraArgs, timeoutMs)
            else -> throw ShellUnavailableException(ShellAccess.state())
        }

    /** dumpsys display → display id（解析不到 null，调用方降级）。 */
    fun resolveDisplayId(uniqueIdContains: String? = null): Int? = when (channel()) {
        "Shizuku" -> ShizukuShell.resolveDisplayId(uniqueIdContains)
        "ADB" -> LocalAdb.resolveDisplayId(uniqueIdContains)
        else -> null
    }

    /** muting：静音 [pkg]（原模式记入台账）。 */
    fun muteAudio(pkg: String, user: Int = 0): ShellResult = when (channel()) {
        "Shizuku" -> ShizukuShell.muteAudio(pkg, user)
        "ADB" -> LocalAdb.muteAudio(pkg, user)
        else -> throw ShellUnavailableException(ShellAccess.state())
    }

    /** 取消 muting：恢复原模式（无记录按 allow）。 */
    fun unmuteAudio(pkg: String, user: Int = 0): ShellResult = when (channel()) {
        "Shizuku" -> ShizukuShell.unmuteAudio(pkg, user)
        "ADB" -> LocalAdb.unmuteAudio(pkg, user)
        else -> throw ShellUnavailableException(ShellAccess.state())
    }

    /** 释放：停掉 [pkg] 在后台屏上的活动。 */
    fun releaseDisplay(pkg: String): ShellResult = when (channel()) {
        "Shizuku" -> ShizukuShell.releaseDisplay(pkg)
        "ADB" -> LocalAdb.releaseDisplay(pkg)
        else -> throw ShellUnavailableException(ShellAccess.state())
    }

    /** 台账里还静音着的 App（进程重启后恢复用）。 */
    fun mutedPackages(): List<String> = when (channel()) {
        "Shizuku" -> ShizukuShell.mutedPackages()
        "ADB" -> LocalAdb.mutedPackages()
        else -> emptyList()
    }

    /** 还声音：逐条恢复台账。 */
    fun restoreAudio(): ShellResult = when (channel()) {
        "Shizuku" -> ShizukuShell.restoreAudio()
        "ADB" -> LocalAdb.restoreAudio()
        else -> ShellResult(-1, "", "") 
    }

    /** 双通道都不可用时的原因（Shizuku 卡片文案）。 */
    fun reason(): String {
        val adb = LocalAdb.state()
        return if (adb is LocalAdb.LocalAdbState.NotPaired || adb is LocalAdb.LocalAdbState.Unsupported)
            ShellAccess.state().reason
        else
            ShellAccess.state().reason + "; and " + adb.label
    }
}

/** M4.3 prootLaunch 结果：exit_code 透传、guest_output（stdout）、stderr。 */
data class ProotResult(
    val exitCode: Int,
    val guestOutput: String,
    val stderr: String,
)
