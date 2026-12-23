package com.dsh.t26;

import android.app.Activity;
import android.content.res.AssetManager;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

public class MainActivity extends Activity {
    static { System.loadLibrary("t26run"); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String abi = android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0] : "arm64";
        String probeAbi = abi.startsWith("x86") ? "x64" : "arm64";
        extractProbes(probeAbi);
        T26Native.run(this, getFilesDir().getAbsolutePath());
        finish();
    }

    private void extractProbes(String abi) {
        AssetManager am = getAssets();
        File shaDir = new File(getFilesDir(), "engine-a1b2c3d4e5f6a7b8");
        shaDir.mkdirs();
        String[] names = {"libdep.so", "test_symlink.so", "test_symlink_slash.so",
                "test_direct.so", "test_missing.so", "test_origin.so"};
        for (String name : names) {
            File out = new File(shaDir, name);
            try (InputStream in = am.open("probes/" + abi + "/" + name);
                 FileOutputStream fos = new FileOutputStream(out)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                out.setExecutable(true, false);
            } catch (Exception e) {
                android.util.Log.e("T26", "extract " + name + " FAILED: " + e);
            }
        }
    }
}
