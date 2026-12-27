package com.dsh.shell

/** JNI bridge to dshshell.so (in-process libnode engine host). */
object EngineNative {
    init { System.loadLibrary("dshshell") }

    /**
     * dlopen libnode (after RTLD_GLOBAL preload of libc++_shared) and run
     * node::Start on a detached thread with the dsh-mobile argv set.
     *
     * @param nativeLibDir APK lib/<abi>/ (nativeLibraryDir) holding libnode.so + libc++_shared.so
     * @param engineDir    files/engine/<sha16>/ (engine cwd; payload root)
     * @param dshHome      DSH_HOME（files/dsh-home：profile 模板已由壳从载荷迁入）
     * @param bridgeFd     socketpair end handed to the engine via DSH_BRIDGE_FD
     * @param ctrlWriteFd  pipe write end dup2'd onto fd 2 (android control notifications)
     * @param host         webserver bind address：回环 "127.0.0.1"（默认）或所选局域网 IP（D-11 LAN 访问）
     * @param trustedHost  LAN 开启时为所选 IP（追加 --trusted-host），回环时为 null
     * @param enginePort  0 = OS-assigned；LAN 开启时固定 8787（设备侧按端口过滤，t1 验收遗留）
     * @return 0 on success, -1 with a logcat reason on failure
     */
    external fun startEngine(
        nativeLibDir: String,
        engineDir: String,
        dshHome: String,
        bridgeFd: Int,
        ctrlWriteFd: Int,
        host: String = "127.0.0.1",
        trustedHost: String? = null,
        enginePort: Int = 0,
    ): Int
}
