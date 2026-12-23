package com.dsh.s2emu;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * S-2-EMU host (t15): minimal app that answers the one question the R4
 * shell-domain probe left open - can an APK app process dlopen libnode.so
 * and a DT_NEEDED libnode.so addon *without* the liblogshim.so shim?
 *
 * Flow in onCreate:
 *   1. System.loadLibrary("node") -> libnode.so from nativeLibraryDir
 *      (APK). Failure here is already the answer; the full dlerror text is
 *      logged.
 *   2. System.loadLibrary("s2emu") -> our JNI probe library.
 *   3. nativeRunProbes(): dlopen libnode by path (RTLD_NOW|RTLD_GLOBAL,
 *      fail-fast), call __android_log_print found via dlsym(RTLD_DEFAULT)
 *      (proves libnode's own liblog relocation resolved), dlopen the linked
 *      addon, dlopen the standard-form addon (contrast case), then
 *      node::Start() a script that requires the linked addon and writes a
 *      result file.
 *   4. WebView loads http://10.0.2.2:8787/index.html; the page calls the
 *      S2Bridge JS interface (enginePing/engineFetch) so the WebView-side
 *      evidence and the native probes land in one capture.
 */
public class MainActivity extends Activity {

    private static final String TAG = "S2EMU";
    private static final String DEFAULT_URL = "http://10.0.2.2:8787/index.html";
    private static final int MAX_BODY = 64 * 1024;

    public String probeJson = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // No layout resource: a bare WebView fills the window.
        WebView web = new WebView(this);
        setContentView(web);

        String loadLibrary = "not-attempted";
        try {
            System.loadLibrary("node");
            loadLibrary = "OK";
        } catch (Throwable t) {
            loadLibrary = "FAIL: " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        log("LOADLIBRARY_NODE=" + loadLibrary);

        String loadProbe = "not-attempted";
        try {
            System.loadLibrary("s2emu");
            loadProbe = "OK";
        } catch (Throwable t) {
            loadProbe = "FAIL: " + t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        log("LOADLIBRARY_S2EMU=" + loadProbe);

        if (!loadLibrary.startsWith("OK") || !loadProbe.startsWith("OK")) {
            log("ABORT_PROBES loadLibrary failed; WebView still loads for C-part evidence");
            wireWebView(web);
            return;
        }

        try {
            File dir = new File(getFilesDir(), "s2emu");
            dir.mkdirs();
            File linked = new File(dir, "hello-addon-linked.node");
            File std = new File(dir, "hello-addon-std.node");
            copyAsset("addons/hello-addon-linked.node", linked);
            copyAsset("addons/hello-addon-std.node", std);
            File script = new File(dir, "node-script.js");
            String scriptBody = "const fs = require('fs');\n"
                    + "const out = { version: process.version, arch: process.arch, platform: process.platform, addon: null, addonStd: null };\n"
                    + "try { const m = require('" + linked.getAbsolutePath() + "'); out.addon = { hello: m.hello(), version: m.version() }; }\n"
                    + "catch (e) { out.addonError = String(e); }\n"
                    + "try { const m2 = require('" + std.getAbsolutePath() + "'); out.addonStd = { hello: m2.hello(), version: m2.version() }; }\n"
                    + "catch (e) { out.addonStdError = String(e); }\n"
                    + "fs.writeFileSync('" + new File(dir, "node-result.json").getAbsolutePath() + "', JSON.stringify(out));\n";
            writeFile(script, scriptBody.getBytes(StandardCharsets.UTF_8));

            probeJson = nativeRunProbes(
                    getApplicationInfo().nativeLibraryDir + "/libnode.so",
                    linked.getAbsolutePath(),
                    std.getAbsolutePath(),
                    script.getAbsolutePath());
            log("PROBES_JSON=" + probeJson);
            File result = new File(dir, "node-result.json");
            if (result.exists()) {
                log("NODE_RESULT=" + readFile(result));
            }
        } catch (Throwable t) {
            log("PROBE_SETUP_FAIL: " + t);
        }

        wireWebView(web);
    }

    private native String nativeRunProbes(String libnodePath, String addonLinkedPath,
                                         String addonStdPath, String scriptPath);

    private void wireWebView(WebView web) {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.setWebContentsDebuggingEnabled(true);
        web.addJavascriptInterface(new S2Bridge(), "S2Bridge");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                log("PAGE_FINISHED url=" + url);
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        String url = getIntent().getStringExtra("url");
        if (url == null) url = DEFAULT_URL;
        log("LOAD_URL=" + url);
        web.loadUrl(url);
    }

    /** JS bridge: the page proves it can reach the engine-side HTTP endpoint. */
    public class S2Bridge {
        @JavascriptInterface
        public String enginePing() {
            return "{\"abi\":\"" + System.getProperty("os.arch", "?") + "\","
                    + "\"loadLibrary\":" + json(probeJson) + "}";
        }

        @JavascriptInterface
        public String engineFetch(String path) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("http://10.0.2.2:8787" + path).openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                c.setRequestMethod("GET");
                int code = c.getResponseCode();
                InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int n;
                while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
                in.close();
                return "{\"http\":" + code + ",\"body\":" + json(new String(buf.toByteArray(), StandardCharsets.UTF_8)) + "}";
            } catch (Throwable t) {
                return "{\"http\":null,\"error\":" + json(String.valueOf(t)) + "}";
            }
        }
    }

    private static String json(String s) {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder(s.length() + 8);
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
                    else b.append(ch);
            }
        }
        b.append('"');
        return b.toString();
    }

    private void copyAsset(String asset, File dest) throws Exception {
        try (InputStream in = getAssets().open(asset); OutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        log("ASSET_COPIED " + asset + " -> " + dest + " (" + dest.length() + " bytes)");
    }

    private void writeFile(File f, byte[] body) throws Exception {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(body);
        }
    }

    private String readFile(File f) {
        try {
            byte[] b = java.nio.file.Files.readAllBytes(f.toPath());
            return new String(b, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "read-fail: " + t;
        }
    }

    public static void log(String line) {
        Log.i(TAG, line);
    }
}
