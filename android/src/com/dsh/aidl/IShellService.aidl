package com.dsh.aidl;

/** FR-SHK-4 · Shizuku user-service AIDL：exec + 轻量文件操作。 */
interface IShellService {
    /** 执行 shell 命令；返回 "exitCode\\noutput"。 */
    String exec(String command, long timeoutMs);
}