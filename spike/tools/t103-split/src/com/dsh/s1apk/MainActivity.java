package com.dsh.s1apk;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * S-1 final APK form: extracts the t10 apk-embed engine payload
 * (assets/engine/engine.zip) on first launch into the fixed app-private
 * dir files/engine/, starts the real DSH engine in-device via
 * node-runner.sh (arm64 libnode under ndk_translation on x86_64 AVDs), and
 * loads the real product first screen in a WebView over 127.0.0.1.
 */
public class MainActivity extends Activity {
    private static final String TAG = "s1apkform";
    static final int PORT = 8788;
    static final String ENGINE_ASSET = "engine/engine.zip";
    static final String EXTRA_ASSET = "engine/closure-extra.zip";
    static final String ENGINE_SHA256 = "22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView web = new WebView(this);
        setContentView(web);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            web.getSettings().setMediaPlaybackRequiresUserGesture(false);
        }
        web.setWebViewClient(new WebViewClient());
        if (android.os.Build.VERSION.SDK_INT >= 19) {
            WebView.setWebContentsDebuggingEnabled(true);
        }
        Intent i = getIntent();
        String url = i != null && i.getStringExtra("url") != null
                ? i.getStringExtra("url") : defaultUrl();
        new Thread(new EngineStarter(url, web)).start();
    }

    private String defaultUrl() {
        return "http://127.0.0.1:" + PORT + "/";
    }

    static String sha256(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder(64);
            for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    void extractAssetZip(String asset, File dest) throws Exception {
        dest.mkdirs();
        InputStream in;
        try {
            in = getAssets().open(asset);
        } catch (java.io.FileNotFoundException missing) {
            // t63: the t30-payload build (-SkipClosure) ships no closure-extra.zip;
            // engine.zip already carries the full closure, so a missing extra
            // asset is the t30 shape, not an error.
            Log.i(TAG, "asset absent, skipping: " + asset);
            return;
        }
        try (InputStream in2 = in;
             ZipInputStream zin = new ZipInputStream(in2)) {
            ZipEntry e;
            byte[] buf = new byte[1 << 16];
            while ((e = zin.getNextEntry()) != null) {
                File out = new File(dest, e.getName());
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (FileOutputStream fo = new FileOutputStream(out)) {
                    int n;
                    while ((n = zin.read(buf)) > 0) fo.write(buf, 0, n);
                }
            }
        }
    }

    static void extractZip(File zip, File dest) throws Exception {
        dest.mkdirs();
        try (ZipInputStream zin = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e;
            byte[] buf = new byte[1 << 16];
            while ((e = zin.getNextEntry()) != null) {
                File out = new File(dest, e.getName());
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (FileOutputStream fo = new FileOutputStream(out)) {
                    int n;
                    while ((n = zin.read(buf)) > 0) fo.write(buf, 0, n);
                }
            }
        }
    }

    // t63: pull the APK-bundled native libs out of the APK zip into files.
    // extractNativeLibs=false leaves the .so entries inside the split APK
    // (readable via ZipFile) without installing them; the bridge dlopens the
    // extracted copies so libnode is never mapped from base.apk 闂?the
    // x86_64 ndk_translation x APK-mmap combination t53 proved fatal.
    void extractApkNativeLib(String entry, File dest) throws Exception {
        dest.getParentFile().mkdirs();
        try (ZipFile zf = new ZipFile(getApplicationInfo().sourceDir)) {
            ZipEntry e = zf.getEntry(entry);
            if (e == null) throw new Exception("apk entry missing: " + entry);
            try (InputStream in = zf.getInputStream(e);
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
    }

    class EngineStarter implements Runnable {
        final String url;
        final WebView web;

        EngineStarter(String url, WebView web) { this.url = url; this.web = web; }

        public void run() {
            File files = getFilesDir();
            File engineZip = new File(files, ENGINE_ASSET);
            File engineRoot;
            try {
                copyAsset(ENGINE_ASSET, engineZip);
                String sha = sha256(engineZip);
                if (!sha.equals(ENGINE_SHA256)) {
                    Log.e(TAG, "engine.zip sha mismatch: " + sha);
                    finishWithError(web, "engine payload sha mismatch: " + sha);
                    return;
                }
                engineRoot = new File(files, "engine");
                extractZip(engineZip, engineRoot);
                // t10's closure misses 23 @deepseek-ai packages the web profile
                // imports at load time; the complete delta rides as a second
                // asset and extracts over the same root.
                extractAssetZip(EXTRA_ASSET, engineRoot);
                Log.i(TAG, "engine extracted: " + engineRoot);
                // t63: stage the APK-bundled native libs as files and load
                // libnode from the file mapping (t53-safe path).
                String abi = android.os.Build.SUPPORTED_ABIS[0];
                File nativeDir = new File(engineRoot, "native/" + abi);
                extractApkNativeLib("lib/" + abi + "/libnode.so",
                        new File(nativeDir, "libnode.so"));
                extractApkNativeLib("lib/" + abi + "/libc++_shared.so",
                        new File(nativeDir, "libc++_shared.so"));
                // t63: libnode.so imports __android_log_print and
                // DT_NEEDEDs liblog.so; under x86_64 ndk_translation the
                // system liblog is not reachable from an app-data dlopen.
                // The shim is built with -soname liblog.so and staged
                // under that exact name, so the bridge can dlopen it
                // globally first and libnode's DT_NEEDED resolves to it.
                extractApkNativeLib("lib/" + abi + "/liblogshim.so",
                        new File(nativeDir, "liblog.so"));
                try {
                    java.nio.file.Files.write(new File(files, "java-marker.txt").toPath(),
                            ("java marker filesDir=" + files.getAbsolutePath() + "\n").getBytes());
                } catch (Exception ignored) { }
                if (EngineBridge.ensureLibnode(files.getAbsolutePath(), abi) != 0) {
                    Log.e(TAG, "ensureLibnode failed filesDir=" + files.getAbsolutePath()
                            + " abi=" + abi);
                    finishWithError(web, "native lib staging failed");
                    return;
                }
            } catch (Exception e) {
                Log.e(TAG, "engine setup failed", e);
                finishWithError(web, "engine setup failed: " + e);
                return;
            }
            startEngine(engineRoot, web);
        }

        void stageRunnerFiles(File engineRoot) throws Exception {
            // The engine entrypoint is @deepseek-ai/dsh's installed-bin
            // (lib/bin.js carries the import.meta.main dispatch guard);
            // bin/dsh.mjs only re-exports it and never runs the CLI.
            new File(engineRoot, "bin").mkdirs();
        }

        void startEngine(File engineRoot, WebView web) {
            File home = new File(getFilesDir(), "dsh-home");
            home.mkdirs();
            File log = new File(getFilesDir(), "engine.log");
            try {
                stageRunnerFiles(engineRoot);
                // installed-bin entry: its import.meta.main guard dispatches
                // runCli() only when it is the process entry module.
                File dsh = new File(engineRoot,
                        "node_modules/@deepseek-ai/dsh/lib/bin.js");
                // node's stdout/stderr (banner + token URL) land in engine.log
                // so the WebView can load the tokenised URL.
                System.setOut(new java.io.PrintStream(new java.io.FileOutputStream(log), true));
                System.setErr(new java.io.PrintStream(new java.io.FileOutputStream(log), true));
                // In-process host: untrusted_app is denied execute_no_trans on
                // app_data_file, so exec'ing the runner ELF is impossible; the
                // bridge dlopens libnode from jniLibs and runs node::Start here.
                final String[] argv = {
                        dsh.getAbsolutePath(),
                        "--profile", "web", "--host", "127.0.0.1",
                        "--port", String.valueOf(PORT), "--no-open"
                };
                Thread engine = new Thread(() -> {
                    try {
                        int rc = EngineBridge.startNode(engineRoot.getAbsolutePath(),
                                home.getAbsolutePath(), argv);
                        Log.i(TAG, "node::Start returned rc=" + rc);
                    } catch (Throwable t) {
                        Log.e(TAG, "engine thread failed", t);
                    }
                }, "s1-engine");
                engine.setDaemon(true);
                engine.start();
                Log.i(TAG, "engine thread started");
                if (!waitForHttp(PORT, 150000)) {
                    Log.e(TAG, "engine http not ready in 150s");
                    finishWithError(web, "engine did not become ready (see engine.log)");
                    return;
                }
                Log.i(TAG, "engine ready, loading " + url);
                String tokenUrl = tokenUrlFromLog(log);
                web.post(() -> web.loadUrl(tokenUrl != null ? tokenUrl : url));
            } catch (Exception e) {
                Log.e(TAG, "engine start failed", e);
                finishWithError(web, "engine start failed: " + e);
            }
        }

        boolean waitForHttp(int port, int timeoutMs) {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                try {
                    java.net.Socket s = new java.net.Socket();
                    s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 1000);
                    s.close();
                    return true;
                } catch (Exception ignored) {
                    try { Thread.sleep(1000); } catch (InterruptedException ie) { return false; }
                }
            }
            return false;
        }

        void finishWithError(WebView web, String msg) {
            web.post(() -> web.loadData("<html><body><h2>S1APKFORM ERROR</h2><pre>"
                    + msg + "</pre></body></html>", "text/html", "UTF-8"));
        }

        String tokenUrlFromLog(File log) {
        try (InputStream in = new FileInputStream(log)) {
            byte[] buf = new byte[1 << 16];
            StringBuilder sb = new StringBuilder();
            int n;
            while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8));
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("http://127\\.0\\.0\\.1:8788/\\?token=[^\\s]+").matcher(sb);
            return m.find() ? m.group() : null;
        } catch (Exception e) {
            return null;
        }
    }

    void copyAsset(String asset, File dest) throws Exception {
            dest.getParentFile().mkdirs();
            try (InputStream in = getAssets().open(asset);
                 FileOutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }

        String esc(String s) { return s.replace(" ", "\\ "); }
    }
}
