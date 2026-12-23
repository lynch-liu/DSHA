package com.dsh.t103;

public class T103Native {
    static native void bootAdjudicate(String filesDir);
    static native void finishInstall(String filesDir, String sha16, String killpoint);
    static native void switchVersion(String filesDir, String sha);
    static native void hardKill();
}
