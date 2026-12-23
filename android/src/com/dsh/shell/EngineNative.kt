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
     * @return 0 on success, -1 with a logcat reason on failure
     */
    external fun startEngine(
        nativeLibDir: String,
        engineDir: String,
        dshHome: String,
        bridgeFd: Int,
        ctrlWriteFd: Int,
    ): Int
}
