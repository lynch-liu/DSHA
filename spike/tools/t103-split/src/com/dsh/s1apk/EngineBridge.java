package com.dsh.s1apk;

/**
 * In-process Node host: the Java side extracts lib/<abi>/{libnode.so,
 * libc++_shared.so} out of the APK zip into files/engine/native/<abi>/
 * (t63: never let libnode map from base.apk — t53 proved that fatal under
 * x86_64 ndk_translation), then ensureLibnode() dlopens them from the file
 * mapping and startNode() calls node::Start on a dedicated thread.
 * Runtime.exec of any app_data_file binary is denied by SELinux
 * (execute_no_trans, untrusted_app), so the engine cannot be forked/exec'd
 * from the app's private dir; hosting node in-process is the
 * shipping-compatible path.
 */
public final class EngineBridge {
    static { System.loadLibrary("node-runner-bridge"); }

    private EngineBridge() {}

    /** Stage the APK-bundled native libs as files and dlopen libnode from
     *  the file mapping; must run before startNode. Returns 0 on success. */
    public static native int ensureLibnode(String filesDir, String abi);

    /** argv[0] = absolute path of bin/dsh.mjs; returns node::Start rc. */
    public static native int startNode(String engineRoot, String home, String[] argv);
}
