package com.dsh.t103;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class MainActivity extends Activity {
    static { System.loadLibrary("t103inst"); }

    private static final String TAG = "T103";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String mode = getIntent().getStringExtra("mode");
        if (mode == null) mode = "boot";
        Log.i(TAG, "mode=" + mode);
        try {
            switch (mode) {
                case "install":
                    install(getIntent().getStringExtra("killpoint"));
                    break;
                case "boot":
                    T103Native.bootAdjudicate(getFilesDir().getAbsolutePath());
                    break;
                case "switch":
                    T103Native.switchVersion(getFilesDir().getAbsolutePath(),
                            getIntent().getStringExtra("sha"));
                    break;
                default:
                    Log.e(TAG, "unknown mode " + mode);
            }
        } catch (Exception e) {
            Log.e(TAG, "fatal: " + e);
        }
        finish();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        // a stale instance must not swallow a fresh am start: re-dispatch now
        String mode = intent.getStringExtra("mode");
        if (mode == null) mode = "boot";
        Log.i(TAG, "mode=" + mode + " (onNewIntent)");
        try {
            switch (mode) {
                case "install":
                    install(intent.getStringExtra("killpoint"));
                    break;
                case "boot":
                    T103Native.bootAdjudicate(getFilesDir().getAbsolutePath());
                    break;
                case "switch":
                    T103Native.switchVersion(getFilesDir().getAbsolutePath(),
                            intent.getStringExtra("sha"));
                    break;
                default:
                    Log.e(TAG, "unknown mode " + mode);
            }
        } catch (Exception e) {
            Log.e(TAG, "fatal: " + e);
        }
        finish();
    }

    /** engine.zip -> files/engine-staging/<sha16>/ -> .installed -> rename to files/engine-<sha16>/ -> symlink+current */
    private void install(String killpoint) throws Exception {
        File zip = new File(getFilesDir(), "engine.zip");
        if (!zip.exists()) { Log.e(TAG, "install: engine.zip missing"); return; }
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[1 << 16];
        try (InputStream in = new FileInputStream(zip)) {
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(String.format("%02x", digest[i]));
        final String sha16 = sb.toString();
        Log.i(TAG, "install: engine.zip sha256=" + bytesToHex(digest) + " sha16=" + sha16);

        File staging = new File(new File(getFilesDir(), "engine-staging"), sha16);
        // D2 layout: version tree is a sibling of the pointer symlink
        // (files/engine-<sha16>/), not a subdirectory of files/engine.
        File finalDir = new File(getFilesDir(), "engine-" + sha16);
        if (staging.exists()) deleteRecursive(staging);
        if (finalDir.exists()) deleteRecursive(finalDir);
        staging.getParentFile().mkdirs();
        staging.mkdirs();

        int count = 0;
        try (ZipInputStream zin = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                File out = new File(staging, e.getName());
                if (e.isDirectory()) { out.mkdirs(); continue; }
                if ("mid_unpack".equals(killpoint) && count == 3) {
                    Log.i(TAG, "install: KILLPOINT mid_unpack reached (3 files written) -> SIGKILL");
                    T103Native.hardKill();
                }
                out.getParentFile().mkdirs();
                FileOutputStream fos = new FileOutputStream(out);
                int r;
                while ((r = zin.read(buf)) > 0) fos.write(buf, 0, r);
                fos.flush();
                fos.getFD().sync();
                fos.close();
                count++;
            }
        }
        Log.i(TAG, "install: unpacked " + count + " files -> staging/" + sha16);

        // .installed marker LAST (D2: integrity evidence written last)
        File marker = new File(staging, ".installed");
        try (FileOutputStream mout = new FileOutputStream(marker)) {
            mout.write((sha16 + "\n").getBytes());
            mout.flush();
            mout.getFD().sync();
        }

        if (killpoint != null && killpoint.equals("after_unpack")) {
            Log.i(TAG, "install: KILLPOINT after_unpack reached -> SIGKILL");
            T103Native.hardKill();
        }

        if (!staging.renameTo(finalDir)) {
            Log.e(TAG, "install: rename staging->final failed");
            return;
        }
        Log.i(TAG, "install: renamed -> files/engine-" + sha16);

        // native: current + symlink + GC + dlopen verify (killpoint before_current applies here)
        T103Native.finishInstall(getFilesDir().getAbsolutePath(), sha16, killpoint);
    }

    private static String bytesToHex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    private static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k);
        }
        f.delete();
    }
}
