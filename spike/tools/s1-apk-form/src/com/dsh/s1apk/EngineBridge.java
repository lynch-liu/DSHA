package com.dsh.s1apk;

/**
 * In-process Node host: dlopen libnode (via the bridge .so's DT_NEEDED from
 * jniLibs) and call node::Start on a dedicated thread. Runtime.exec of any
 * app_data_file binary is denied by SELinux (execute_no_trans, untrusted_app),
 * so the engine cannot be forked/exec'd from the app's private dir; hosting
 * node in-process is the shipping-compatible path.
 */
public final class EngineBridge {
    static { System.loadLibrary("node-runner-bridge"); }

    private EngineBridge() {}

    /** argv[0] = absolute path of bin/dsh.mjs; returns node::Start rc. */
    public static native int startNode(String engineRoot, String home, String[] argv);
}
