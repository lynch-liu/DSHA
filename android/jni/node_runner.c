/*
 * Executable entry point for plugin-owned Node child processes.
 *
 * The APK already ships libnode.so for the in-process engine. Linking this
 * launcher into the APK's native library directory gives that same runtime a
 * second, executable entry point without executing files extracted from
 * app_data_file.
 *
 * M4.1 linker64 穿墙（D-12）生态适配：BILLING/BILLION_CONTEXT_NODE 指向的本 runner
 * 是生态动态二进制（ET_DYN）。app 私有目录（app_data_file）副本直跑会被 W^X /
 * execute_no_trans neverallow 挡死（直跑 error=13，spike T1/T4），改经
 * `/system/bin/linker64 <runner> <args...>` 由 linker64 以 system 域身份 mmap
 * 加载、exit code 透传（spike T2：API35 模拟器 x86_64 + API37 真机 arm64 双验证
 * exit=42 全绿，见 repo/spike/execwall/REPORT.md）。linker64 作为 interpreter 被
 * exec 时目标进程收到的 argv 保留原向量：argv[0]=/system/bin/linker64、
 * argv[1]=runner 路径、其后为业务参数——故此处做 argv 归一化，使 linker64 调用
 * 与 nativeLibraryDir 直跑对 node_start 完全等价；nativeLibraryDir 直跑出口
 * （本文件唯一既有 execve 出口）行为一字不变（D-12 红线）。
 */
#include <stdio.h>
#include <string.h>

extern int node_start(int argc, char **argv) __asm__("_ZN4node5StartEiPPc");

// Bionic rejects ARM64 executables whose TLS segment is aligned below 64.
// libnode carries a large TLS alignment; keep the launcher's own TLS segment
// at the same alignment even though this entry point has no thread-local data.
__thread char node_runner_tls_anchor __attribute__((used, aligned(64)));

// linker64 interpreter 调用时的 argv[0]（spike exec 形态：
// arrayOf("/system/bin/linker64", binaryPath, *args)）。
#define LINKER64_PATH "/system/bin/linker64"

int main(int argc, char **argv) {
    // M4.1 linker64 穿墙（D-12）：仅当以 linker64 interpreter 形态被拉起时剥掉
    // argv[0]，让 node_start 收到与 nativeLibraryDir 直跑一致的
    // [runnerPath, ...args]；exit code 由 node_start 透传（return 即回传）。
    if (argc >= 2 && argv[0] != NULL && strcmp(argv[0], LINKER64_PATH) == 0) {
        argv += 1;
        argc -= 1;
    }
    return node_start(argc, argv);
}
