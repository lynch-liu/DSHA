package com.dsh.shell;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;

/**
 * t7 真机演练入口：把 EngineDrill20 的 20 次演练跑在真机（OnePlus 7T Pro / AVD）上。
 * 结果摘要写入外部 files 目录（adb 可拉取），详细日志走 logcat。
 *
 * 用法：adb shell am start -n com.dsh.shell/.Drill20Activity
 *       adb shell am force-stop com.dsh.shell   （结束后）
 */
public class Drill20Activity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        new Thread(this::runDrill, "drill20").start();
    }

    private void runDrill() {
        File summary = new File(getExternalFilesDir(null), "drill20-summary.txt");
        try (java.io.OutputStream out = new java.io.FileOutputStream(summary)) {
            System.setOut(new java.io.PrintStream(out, true));
            // 真机参数：engine.zip 位置（adb push 到外部 files）+ 证据目录（外部 files）
            File external = getExternalFilesDir(null);
            File zip = new File(external, "engine.zip");
            File evidence = new File(external, "drill-journal");
            evidence.mkdirs();
            System.setProperty("drill.zip", zip.getAbsolutePath());
            System.setProperty("drill.evidence", evidence.getAbsolutePath());

            Class<?> drill = Class.forName("EngineDrill20");
            Method main = drill.getMethod("main", String[].class);
            main.invoke(null, (Object) new String[0]);
        } catch (Throwable t) {
            Log.e("Drill20Activity", "drill crashed: " + t, t);
            writeSummary("CRASH: " + t);
        }
        handler.post(this::finish);
    }

    private void writeSummary(String s) {
        try {
            File f = new File(getExternalFilesDir(null), "drill20-summary.txt");
            try (OutputStream out = new FileOutputStream(f)) {
                out.write((s + "\n").getBytes());
            }
        } catch (Exception ignored) { }
    }
}
