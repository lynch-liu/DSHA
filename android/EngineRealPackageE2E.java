import com.dsh.shell.EngineDownloader;
import com.dsh.shell.EngineInstaller;
import com.dsh.shell.EngineManifest;
import com.dsh.shell.EngineUpdateJournal;
import com.dsh.shell.EngineUpdater;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * t5 [B2] 真实包端到端演练（主机侧，非 Android 设备）：
 *   阶段0 壳清单门禁：EngineUpdater.check(raw, …, shellVersionCode=1, 当前=0.3.0-rc.4) 必须判 Available；
 *   阶段1 用当前真实 engine.zip（默认 out/engine/engine.zip，0.4.0-rc.1 全量基线包）走 EngineUpdater 全链路 → 升级成功；
 *   阶段2 人为破坏探针 → 自动回滚，旧版立即可用；
 *   阶段3 upgradeStaged（UI 双确认安装路径）成功 + 探针失败回滚；
 *   阶段4 受保护基线：GC 不删基线、current 读失败回落基线、App/引擎独立（payload 变化不重装）。
 * 传输层用真实 EngineDownloader.HttpFetcher（HttpURLConnection + Range 续传），
 * 清单签名走真实 Ed25519 链路。运行：
 *   java -cp build/shim;build/engine-update-check-out;build/json-real.jar;build/classpath-combined.jar;kotlin-stdlib.jar EngineRealPackageE2E
 * 真实包常量不再写死：
 *   -Dreal.zip=<zip>            默认 C:\LOCAL\DSHA\repo\out\engine\engine.zip
 *   -Dreal.manifest=<file>      可选：publish-engine manifest 产出的壳清单（engine-latest.json）。给定时沿用其
 *                               engine/zip/compat/notes/publishedAt/revertTo 字段，并把 zip.sha256/size 与实际
 *                               zip 逐字节复检；不一致直接中止（防止测到旧包/错包）。
 *   -Dengine.version=0.4.0-rc.1 -Dengine.dshVersion=… -Dengine.nodeVersion=24.22.3   无清单模式下的标签（默认 0.4.0-rc.1）
 *   -Dreal.sha256=<hex> -Dreal.size=<bytes>   可选显式期望值（缺省由 zip 流式 SHA-256 / 文件长度得出）
 *   -Dengine.baseline=0.3.0-rc.4 -Dshell.versionCode=1 -Dmanifest.minShellVersionCode=1
 * 注意：-Dreal.manifest 要的是壳更新清单（out/release/engine-latest.json），不是 out/engine/engine-manifest.json（打包清单，另一 schema）。
 */
public class EngineRealPackageE2E {
    static int passed = 0, failed = 0;
    static final String DEFAULT_ZIP = "C:\\LOCAL\\DSHA\\repo\\out\\engine\\engine.zip";
    static final String DEFAULT_ENGINE_VERSION = "0.4.0-rc.1";
    /** 真机出厂装载的旧版标签；新清单 engine.version 必须严格大于它（壳 only-up 门禁）。 */
    static final String BASELINE_VERSION = System.getProperty("engine.baseline", "0.3.0-rc.4");
    /** 现行壳 AndroidManifest versionCode=1（2026-12-28 队长裁定：发布清单 --min-shell-version-code 1，不改壳）。 */
    static final int SHELL_VERSION_CODE = Integer.getInteger("shell.versionCode", 1);
    static String ZIP_PATH;
    static String REAL_SHA256;
    static long REAL_SIZE;
    static String REAL_VERSION;
    static String REAL_DSH_VERSION;
    static String REAL_NODE_VERSION;
    /** 非空 = 用发布清单做模板；空 = 按属性/文件摘要构造演练清单。 */
    static String REAL_TEMPLATE = null;
    static File filesDir;

    static void check(String name, boolean cond) {
        if (cond) { passed++; System.out.println("PASS: " + name); }
        else { failed++; System.out.println("FAIL: " + name); }
    }

    static String sha256Hex(byte[] b) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : d) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** 流式摘要（真实包 129+ MiB，不整包读入堆）。 */
    static String sha256File(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest()) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** 解析真实包对象：-Dreal.manifest（发布清单为模板）优先；否则属性标签 + 文件现算 sha/size。两者都与实际 zip 复检。 */
    static void loadRealPackage() throws Exception {
        ZIP_PATH = System.getProperty("real.zip", DEFAULT_ZIP);
        File zf = new File(ZIP_PATH);
        if (!zf.isFile()) throw new IllegalStateException("real engine zip not found: " + ZIP_PATH);
        String manifestPath = System.getProperty("real.manifest", "").trim();
        if (!manifestPath.isEmpty()) {
            File mf = new File(manifestPath);
            if (!mf.isFile()) throw new IllegalStateException("real manifest not found: " + manifestPath);
            REAL_TEMPLATE = new String(java.nio.file.Files.readAllBytes(mf.toPath()), StandardCharsets.UTF_8);
            // PowerShell/编辑器可能写 UTF-8 BOM，org.json 不接受，先剥掉。
            if (REAL_TEMPLATE.startsWith("\uFEFF")) REAL_TEMPLATE = REAL_TEMPLATE.substring(1);
            JSONObject raw = new JSONObject(REAL_TEMPLATE);
            JSONObject eng = raw.getJSONObject("engine");
            REAL_VERSION = eng.getString("version");
            REAL_DSH_VERSION = eng.optString("dshVersion", "");
            REAL_NODE_VERSION = eng.optString("nodeVersion", "");
            JSONObject z = raw.getJSONObject("zip");
            REAL_SHA256 = z.getString("sha256").trim().toLowerCase(java.util.Locale.ROOT);
            REAL_SIZE = z.getLong("size");
        } else {
            REAL_VERSION = System.getProperty("engine.version", DEFAULT_ENGINE_VERSION);
            REAL_DSH_VERSION = System.getProperty("engine.dshVersion", REAL_VERSION);
            REAL_NODE_VERSION = System.getProperty("engine.nodeVersion", "24.22.3");
            REAL_SHA256 = System.getProperty("real.sha256", "").trim().toLowerCase(java.util.Locale.ROOT);
            REAL_SIZE = Long.getLong("real.size", -1L);
        }
        String actualSha = sha256File(zf);
        long actualSize = zf.length();
        if (REAL_SHA256.isEmpty()) REAL_SHA256 = actualSha;
        if (REAL_SIZE < 0) REAL_SIZE = actualSize;
        String src = REAL_TEMPLATE != null ? "manifest=" + manifestPath : "file digest + properties";
        if (!actualSha.equals(REAL_SHA256) || actualSize != REAL_SIZE) {
            throw new IllegalStateException("real engine zip mismatch (" + src + "): actual=" + actualSize
                    + " B sha256=" + actualSha + ", expected=" + REAL_SIZE + " B sha256=" + REAL_SHA256);
        }
        System.out.println("real package: " + ZIP_PATH + " | " + actualSize + " B | sha256=" + actualSha
                + " | engine.version=" + REAL_VERSION + " dshVersion=" + REAL_DSH_VERSION
                + " nodeVersion=" + REAL_NODE_VERSION + " | baseline=" + BASELINE_VERSION
                + " | shellVersionCode=" + SHELL_VERSION_CODE + " | source=" + src);
        System.out.flush();
    }

    static void writeFile(File f, String s) throws Exception {
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }

    static byte[] zipOf(String... pathAndContent) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            for (int i = 0; i < pathAndContent.length; i += 2) {
                zos.putNextEntry(new ZipEntry(pathAndContent[i]));
                zos.write(pathAndContent[i + 1].getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    static void unpack(byte[] data, File dest) throws Exception {
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                File out = new File(dest, e.getName());
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                }
            }
        }
    }

    static void deleteRec(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteRec(k);
        f.delete();
    }

    /** 装机同款路径：staging 解包 → commitEngineTree 原子提交 → current 指针。 */
    static String installZip(File dir, byte[] zipBytes) throws Exception {
        String sha16 = sha256Hex(zipBytes).substring(0, 16);
        File staging = new File(dir, "engine-staging/" + sha16);
        deleteRec(staging);
        staging.mkdirs();
        unpack(zipBytes, staging);
        if (EngineInstaller.INSTANCE.commitEngineTree(dir, staging, sha16) == null) {
            throw new IllegalStateException("commitEngineTree failed for " + sha16);
        }
        EngineInstaller.INSTANCE.writeCurrent(dir, sha16);
        return sha16;
    }

    /** 签名清单（canonical 由真实 canonicalWithoutSig 生成，Ed25519 真签；sha/size 由调用方提供，避免整包读入内存）。 */
    static String signManifest(PrivateKey priv, String version, String sha, long size, String keyId, String url) throws Exception {
        JSONObject raw = new JSONObject();
        raw.put("format", 1);
        raw.put("channel", "dev");
        JSONObject engine = new JSONObject();
        engine.put("version", version);
        engine.put("dshVersion", "0.3.0-rc.4");
        engine.put("nodeVersion", "v24.22.3");
        raw.put("engine", engine);
        JSONObject zipObj = new JSONObject();
        zipObj.put("name", "engine-" + version + ".zip");
        zipObj.put("size", size);
        zipObj.put("sha256", sha);
        zipObj.put("urls", new JSONArray(new String[] { url }));
        raw.put("zip", zipObj);
        JSONObject compat = new JSONObject();
        compat.put("minShellVersionCode", 100);
        compat.put("bridgeProtocol", 1);
        compat.put("abi", new JSONArray(new String[] { "arm64-v8a" }));
        compat.put("minSdk", 34);
        raw.put("compat", compat);
        JSONObject notes = new JSONObject();
        notes.put("zh", "真实包演练");
        notes.put("en", "real package drill");
        raw.put("notes", notes);
        raw.put("publishedAt", 1766000000000L);
        raw.put("revertTo", "0.3.0");
        String canonical = EngineManifest.INSTANCE.canonicalWithoutSig(raw);
        Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(priv);
        sig.update(canonical.getBytes(StandardCharsets.UTF_8));
        JSONObject sigObj = new JSONObject();
        sigObj.put("algo", "ed25519");
        sigObj.put("keyId", keyId);
        sigObj.put("value", Base64.getEncoder().encodeToString(sig.sign()));
        raw.put("sig", sigObj);
        return raw.toString();
    }

    /**
     * 真实包演练清单：有发布清单模板则原样沿用其 engine/zip/compat/notes/publishedAt/revertTo，
     * 只把 zip.urls 换成本机演练 HTTP 服务并改用 e2e 测试密钥重签（生产私钥不在主机侧）。
     * 无模板则按 -Dengine.* / -Dmanifest.* 构造发布形状的清单（minShellVersionCode 默认 1、bridgeProtocol 2、minSdk 34）。
     * 签名走 typed canonical（canonicalWithoutSig(Manifest)），与壳校验完全同口径（含 revertTo=null 整键剔除）。
     */
    static String signRealManifest(PrivateKey priv, String keyId, String url) throws Exception {
        JSONObject raw;
        if (REAL_TEMPLATE != null) {
            raw = new JSONObject(REAL_TEMPLATE);
        } else {
            raw = new JSONObject();
            raw.put("format", 1);
            raw.put("channel", System.getProperty("engine.channel", "stable"));
            JSONObject engine = new JSONObject();
            engine.put("version", REAL_VERSION);
            engine.put("dshVersion", REAL_DSH_VERSION);
            engine.put("nodeVersion", REAL_NODE_VERSION);
            raw.put("engine", engine);
            JSONObject zipObj = new JSONObject();
            zipObj.put("name", "engine-" + REAL_VERSION + ".zip");
            zipObj.put("size", REAL_SIZE);
            zipObj.put("sha256", REAL_SHA256);
            zipObj.put("urls", new JSONArray(new String[] { url }));
            raw.put("zip", zipObj);
            JSONObject compat = new JSONObject();
            compat.put("minShellVersionCode", Integer.getInteger("manifest.minShellVersionCode", 1));
            compat.put("bridgeProtocol", 2);
            compat.put("abi", new JSONArray(new String[] { "arm64-v8a" }));
            compat.put("minSdk", 34);
            raw.put("compat", compat);
            JSONObject notes = new JSONObject();
            notes.put("zh", "真实包升级演练：" + REAL_VERSION);
            notes.put("en", "Real package upgrade drill: " + REAL_VERSION);
            raw.put("notes", notes);
            raw.put("publishedAt", System.currentTimeMillis());
            raw.put("revertTo", BASELINE_VERSION);
        }
        raw.getJSONObject("zip").put("urls", new JSONArray(new String[] { url }));
        JSONObject sig = new JSONObject();
        sig.put("algo", EngineManifest.ALGO_ED25519);
        sig.put("keyId", keyId);
        sig.put("value", "");
        raw.put("sig", sig);
        EngineManifest.Manifest m = EngineManifest.INSTANCE.parse(raw.toString());
        if (m == null) throw new IllegalStateException("real drill manifest template is not parseable");
        String canonical = EngineManifest.INSTANCE.canonicalWithoutSig(m);
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(priv);
        signer.update(canonical.getBytes(StandardCharsets.UTF_8));
        sig.put("value", Base64.getEncoder().encodeToString(signer.sign()));
        return raw.toString();
    }

    static boolean journalHas(String needle) throws Exception {
        File j = new File(filesDir, EngineUpdateJournal.FILE_NAME);
        if (!j.isFile()) return false;
        for (String line : java.nio.file.Files.readAllLines(j.toPath())) {
            if (line.contains(needle)) return true;
        }
        return false;
    }

    public static void main(String[] args) throws Exception {
        loadRealPackage();
        File base = new File(System.getProperty("java.io.tmpdir"), "e2e-t5-" + System.nanoTime());
        filesDir = new File(base, "files");
        filesDir.mkdirs();

        // 受信密钥表（keyId=e2e-key）
        KeyPairGenerator gen = KeyPairGenerator.getInstance("Ed25519");
        gen.initialize(255);
        KeyPair kp = gen.generateKeyPair();
        Map<String, PublicKey> trusted = new HashMap<>();
        trusted.put("e2e-key", kp.getPublic());
        JSONObject keys = new JSONObject();
        JSONArray arr = new JSONArray();
        JSONObject e = new JSONObject();
        e.put("keyId", "e2e-key");
        e.put("publicKey", Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()));
        arr.put(e);
        keys.put("keys", arr);
        writeFile(new File(filesDir, "engine-trusted-keys.json"), keys.toString());

        // HTTP 服务：真实包 + 各演练小包（传输层走真实 HttpFetcher）
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/engine.zip", ex -> {
            try (FileInputStream in = new FileInputStream(ZIP_PATH); OutputStream out = ex.getResponseBody()) {
                ex.sendResponseHeaders(200, REAL_SIZE);
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } catch (Exception ignored) { }
        });
        byte[] smallOld = zipOf("engine.json",
                "{\"engine\":{\"version\":\"0.3.0\",\"dshVersion\":\"0.3.0-rc.4\"}}",
                "package.json", "{\"name\":\"engine\"}",
                "node_modules/@deepseek-ai/dsh/package.json", "{\"version\":\"0.3.0\"}");
        byte[] v050 = zipOf("engine.json",
                "{\"engine\":{\"version\":\"0.5.0\",\"dshVersion\":\"0.3.0-rc.4\"}}",
                "package.json", "{\"name\":\"engine\"}",
                "node_modules/@deepseek-ai/dsh/package.json", "{\"version\":\"0.5.0\"}",
                "extra-v050.txt", "v050");
        byte[] v060 = zipOf("engine.json",
                "{\"engine\":{\"version\":\"0.6.0\",\"dshVersion\":\"0.3.0-rc.4\"}}",
                "package.json", "{\"name\":\"engine\"}",
                "node_modules/@deepseek-ai/dsh/package.json", "{\"version\":\"0.6.0\"}",
                "extra-v060.txt", "v060");
        byte[] v070 = zipOf("engine.json",
                "{\"engine\":{\"version\":\"0.7.0\",\"dshVersion\":\"0.3.0-rc.4\"}}",
                "package.json", "{\"name\":\"engine\"}",
                "node_modules/@deepseek-ai/dsh/package.json", "{\"version\":\"0.7.0\"}",
                "extra-v070.txt", "v070");
        server.createContext("/v050.zip", ex -> { try (OutputStream out = ex.getResponseBody()) {
            ex.sendResponseHeaders(200, v050.length); out.write(v050);
        } catch (Exception ignored) { } });
        server.createContext("/v060.zip", ex -> { try (OutputStream out = ex.getResponseBody()) {
            ex.sendResponseHeaders(200, v060.length); out.write(v060);
        } catch (Exception ignored) { } });
        server.createContext("/v070.zip", ex -> { try (OutputStream out = ex.getResponseBody()) {
            ex.sendResponseHeaders(200, v070.length); out.write(v070);
        } catch (Exception ignored) { } });
        server.start();
        String baseUrl = "http://127.0.0.1:" + port;

        // ---- 出厂状态：0.3.0 已装 + 受保护基线登记（APK 内嵌载荷口径）----
        String oldSha = installZip(filesDir, smallOld);
        writeFile(new File(filesDir, EngineInstaller.BASELINE_SHA16_FILE), oldSha);
        check("setup: current=0.3.0 installed", oldSha.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("setup: baseline marker registered", oldSha.equals(EngineInstaller.INSTANCE.baselineSha16(filesDir)));

        EngineDownloader.Fetcher fetcher = new EngineDownloader.HttpFetcher();
        System.out.println("sha old=" + sha256Hex(smallOld).substring(0, 16)
                + " v050=" + sha256Hex(v050).substring(0, 16)
                + " v060=" + sha256Hex(v060).substring(0, 16)
                + " v070=" + sha256Hex(v070).substring(0, 16));
        // Kotlin 函数类型参数（非 SAM）：Java 侧用原始型 Function1 匿名子类喂空实现
        kotlin.jvm.functions.Function1 noopState = new kotlin.jvm.functions.Function1() {
            public Object invoke(Object s) { return kotlin.Unit.INSTANCE; }
        };
        kotlin.jvm.functions.Function1 noopProgress = new kotlin.jvm.functions.Function1() {
            public Object invoke(Object bytes) { return kotlin.Unit.INSTANCE; }
        };
        EngineUpdater.EngineProbe okProbe = f -> new EngineUpdater.ProbeResult(true, "");
        EngineUpdater.EngineProbe badProbe = f -> new EngineUpdater.ProbeResult(false, "人为破坏：引擎 HTTP 探活失败");

        // ---- 阶段1：真实包升级成功 ----
        String realSha16 = REAL_SHA256.substring(0, 16);
        System.out.println("phase1: signing manifest for real package"); System.out.flush();
        String m040 = signRealManifest(kp.getPrivate(), "e2e-key", baseUrl + "/engine.zip");
        EngineManifest.Manifest m040p = EngineManifest.INSTANCE.parse(m040);
        EngineUpdater.CheckResult chk = EngineUpdater.INSTANCE.check(
                m040, trusted, java.util.Arrays.asList("arm64-v8a"), 37, SHELL_VERSION_CODE, BASELINE_VERSION);
        check("phase0: shell check accepts " + REAL_VERSION + " over " + BASELINE_VERSION
                + " (shellVersionCode=" + SHELL_VERSION_CODE + ", minShellVersionCode=from manifest)", 
                chk instanceof EngineUpdater.CheckResult.Available);
        System.out.println("phase1: manifest signed, starting upgrade (download+install+probe)"); System.out.flush();
        System.out.println("phase1: manifest parsed+verified, calling upgrade"); System.out.flush();
        EngineUpdater.UpgradeResult r1 = EngineUpdater.INSTANCE.upgrade(
                filesDir, new EngineUpdater.UpdateInfo(m040p, realSha16),
                trusted, fetcher, okProbe, BASELINE_VERSION, noopState, noopProgress);
        check("phase1: real package upgrade committed (" + REAL_VERSION + ", " + REAL_SIZE + " B)",
                r1 instanceof EngineUpdater.UpgradeResult.Committed);
        File curFile = new File(filesDir, EngineInstaller.ENGINE_CURRENT);
        System.out.println("phase1: engine-current exists=" + curFile.isFile()
                + (curFile.isFile() ? " content=[" + new String(java.nio.file.Files.readAllBytes(curFile.toPath())) + "]" : ""));
        check("phase1: current points to real sha16", realSha16.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("phase1: new tree .installed present",
                new File(filesDir, "engine-" + realSha16 + "/.installed").isFile());
        check("phase1: old tree kept as protected baseline (GC protects baseline marker)",
                new File(filesDir, "engine-" + oldSha).isDirectory());
        check("phase1: protected baseline marker unchanged (still shipped 0.3.0)",
                oldSha.equals(EngineInstaller.INSTANCE.baselineSha16(filesDir)));
        check("phase1: journal records commit", journalHas("\"op\":\"commit\""));

        // ---- 阶段2：人为破坏探针 → 自动回滚，旧版立即可用 ----
        String sha050 = sha256Hex(v050).substring(0, 16);
        String m050 = signManifest(kp.getPrivate(), "0.5.0", sha256Hex(v050), v050.length, "e2e-key", baseUrl + "/v050.zip");
        System.out.println("phase2: signed 0.5.0 manifest, calling upgrade with bad probe"); System.out.flush();
        EngineUpdater.UpgradeResult r2 = EngineUpdater.INSTANCE.upgrade(
                filesDir, new EngineUpdater.UpdateInfo(EngineManifest.INSTANCE.parse(m050), sha050),
                trusted, fetcher, badProbe, REAL_VERSION, noopState, noopProgress);
        check("phase2: probe failure -> RolledBack", r2 instanceof EngineUpdater.UpgradeResult.RolledBack);
        check("phase2: rolled back to real " + REAL_VERSION + " (real sha16)", realSha16.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("phase2: old version immediately usable (.installed intact)",
                new File(filesDir, "engine-" + realSha16 + "/.installed").isFile());
        check("phase2: failed new tree removed", !new File(filesDir, "engine-" + sha050).exists());
        check("phase2: journal records probe-failed rollback", journalHas("probe-failed"));

        // ---- 阶段3：upgradeStaged（UI 双确认安装路径）----
        String sha060 = sha256Hex(v060).substring(0, 16);
        new File(filesDir, "engine-staging").mkdirs();
        File stagedZip = new File(filesDir, "engine-staging/engine.zip");
        try (FileOutputStream fos = new FileOutputStream(stagedZip)) { fos.write(v060); }
        File stagedTree = new File(filesDir, "engine-staging/tree");
        deleteRec(stagedTree);
        stagedTree.mkdirs();
        unpack(v060, stagedTree);
        String m060 = signManifest(kp.getPrivate(), "0.6.0", sha256Hex(v060), v060.length, "e2e-key", baseUrl + "/v060.zip");
        System.out.println("phase3: staged 0.6.0 tree ready, calling upgradeStaged"); System.out.flush();
        EngineUpdater.UpgradeResult r3 = EngineUpdater.INSTANCE.upgradeStaged(
                filesDir, new EngineUpdater.UpdateInfo(EngineManifest.INSTANCE.parse(m060), sha060),
                stagedTree, okProbe, REAL_VERSION, noopState);
        check("phase3: staged upgrade committed", r3 instanceof EngineUpdater.UpgradeResult.Committed);
        check("phase3: current = 0.6.0", sha060.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));

        String sha070 = sha256Hex(v070).substring(0, 16);
        new File(filesDir, "engine-staging").mkdirs();
        File stagedZip2 = new File(filesDir, "engine-staging/engine.zip");
        try (FileOutputStream fos = new FileOutputStream(stagedZip2)) { fos.write(v070); }
        File stagedTree2 = new File(filesDir, "engine-staging/tree");
        deleteRec(stagedTree2);
        stagedTree2.mkdirs();
        unpack(v070, stagedTree2);
        String m070 = signManifest(kp.getPrivate(), "0.7.0", sha256Hex(v070), v070.length, "e2e-key", baseUrl + "/v070.zip");
        System.out.println("phase3: staged 0.7.0 tree ready, calling upgradeStaged with bad probe"); System.out.flush();
        EngineUpdater.UpgradeResult r4 = EngineUpdater.INSTANCE.upgradeStaged(
                filesDir, new EngineUpdater.UpdateInfo(EngineManifest.INSTANCE.parse(m070), sha070),
                stagedTree2, badProbe, "0.6.0", noopState);
        check("phase3: staged probe failure -> RolledBack", r4 instanceof EngineUpdater.UpgradeResult.RolledBack);
        check("phase3: rolled back to 0.6.0", sha060.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("phase3: 0.6.0 immediately usable", new File(filesDir, "engine-" + sha060 + "/.installed").isFile());
        check("phase3: failed staged tree removed", !new File(filesDir, "engine-" + sha070).exists());

        // ---- 阶段4：受保护基线 + App/引擎独立 ----
        EngineInstaller.INSTANCE.gcKeep(filesDir, sha060);
        check("phase4: GC keeps protected baseline (0.3.0 tree)", new File(filesDir, "engine-" + oldSha).isDirectory());
        new File(filesDir, EngineInstaller.ENGINE_CURRENT).delete();
        check("phase4: current unreadable -> baseline fallback",
                oldSha.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("phase4: decideEnsure keeps current on payload change",
                EngineInstaller.EnsureDecision.KEEP_CURRENT ==
                        EngineInstaller.INSTANCE.decideEnsure(sha060, "ffffffffffffffff", true, false));
        check("phase4: decideEnsure falls back to baseline when current broken",
                EngineInstaller.EnsureDecision.FALLBACK_BASELINE ==
                        EngineInstaller.INSTANCE.decideEnsure("deadbeefdeadbeef", oldSha, false, true));
        check("phase4: decideEnsure reinstalls when nothing valid",
                EngineInstaller.EnsureDecision.REINSTALL_FROM_ASSETS ==
                        EngineInstaller.INSTANCE.decideEnsure("deadbeefdeadbeef", oldSha, false, false));

        server.stop(0);
        System.out.println("RESULT passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    static byte[] readAll(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }
}
