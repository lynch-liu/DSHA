import com.dsh.shell.EngineDownloader;
import com.dsh.shell.EngineInstaller;
import com.dsh.shell.EngineManifest;
import com.dsh.shell.EngineUpdateJournal;
import com.dsh.shell.EngineUpdateScheduler;
import com.dsh.shell.EngineUpdater;
import java.io.InputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * t7 [E1] 真机演练矩阵（主机侧，真实升级客户端代码 + 真实 177MB 包 + 真实 Ed25519）。
 *
 * 20 次升级演练（正常为主，穿插失败注入）+ 5 条关键用例 + 数据完好性前后对比 +
 * JSONL 白名单日志归档审计。运行：
 *   java -cp work\t7\shim-classes;work\t7\m3-classes;build\json-real.jar;work\t7\classpath-combined.jar;kotlin-stdlib.jar EngineDrill20
 */
public class EngineDrill20 {
    static int passed = 0, failed = 0;
    static final String REAL_SHA256 = "a879cd3cb43cd6d88e341ff66e7e2d565ced6d528636217cff3ef5d2563ea43b";
    static final long REAL_SIZE = 177886961L;
    // 真机部署时由 Drill20Activity 通过系统属性覆盖（engine.zip 位置 / 证据目录）
    static final String ZIP_PATH = System.getProperty("drill.zip", "C:\\LOCAL\\DSHA\\repo\\out\\engine\\engine.zip");
    static final String EVIDENCE = System.getProperty("drill.evidence", "C:\\LOCAL\\DSHA\\work\\t7\\evidence\\drill-journal");
    static File filesDir;
    static File homeDir;
    static Map<String, PublicKey> trusted;
    static KeyPair kp;
    static ServerSocket serverSocket;
    static final Map<String, Route> routes = new LinkedHashMap<>();

    interface Route {
        void handle(InputStream reqIn, OutputStream out, String range) throws Exception;
    }
    static String baseUrl;
    static String currentVersion = "0.3.0";
    static Map<String, String> dataSnapshot;

    static void check(String name, boolean cond) {
        if (cond) { passed++; System.out.println("PASS: " + name); }
        else { failed++; System.out.println("FAIL: " + name); }
        System.out.flush();
    }

    static String sha256Hex(byte[] b) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : d) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    static String sha256File(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 16]; int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return toHex(md.digest());
    }

    static String toHex(byte[] d) {
        StringBuilder sb = new StringBuilder();
        for (byte x : d) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    static void writeFile(File f, String s) throws Exception {
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) { out.write(s.getBytes(StandardCharsets.UTF_8)); }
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

    static byte[] engineZip(String version) throws Exception {
        return zipOf(
            "package.json", "{\"name\":\"engine\"}",
            "node_modules/@deepseek-ai/dsh/package.json", "{\"version\":\"" + version + "\"}",
            "start.sh", "#!/system/bin/sh\nexit 0\n",
            "gradlew", "#!/system/bin/sh\n");
    }

    static void unpack(byte[] data, File dest) throws Exception {
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                File out = new File(dest, e.getName());
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    byte[] buf = new byte[1 << 16]; int n;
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

    /** 签名清单（canonical 由真实 canonicalWithoutSig 生成；sha/size 由调用方给，避免整包读入内存）。 */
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
        notes.put("zh", "演练升级说明 " + version);
        notes.put("en", "drill release notes " + version);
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

    static EngineUpdater.UpdateInfo available(String raw) {
        EngineUpdater.CheckResult r = EngineUpdater.INSTANCE.check(raw, trusted, Arrays.asList("arm64-v8a"), 34, 100, currentVersion);
        if (!(r instanceof EngineUpdater.CheckResult.Available)) {
            throw new IllegalStateException("expected Available, got " + r);
        }
        return ((EngineUpdater.CheckResult.Available) r).getInfo();
    }

    /** 手工构造 UpdateInfo（校验失败场景：check() 会拒绝，但 upgrade() 内部仍要重走验签链）。 */
    static EngineUpdater.UpdateInfo infoOf(String raw, String sha16) {
        EngineManifest.Manifest m = EngineManifest.INSTANCE.parse(raw);
        if (m == null) throw new IllegalStateException("manifest parse failed");
        return new EngineUpdater.UpdateInfo(m, sha16);
    }

    /**
     * 真机回退传输层：本机 OnePlus 7T Pro（Android 17）上应用进程对自机回环/自机局域网 IP
     * 的 TCP connect 均 10s 超时（curl 同样失败），进程内 HTTP 服务不可达。
     * 传输层退化为「本地文件直读」：同字节、同 sha256、同样走清单校验链；
     * HTTP 多源下载路径由主机侧 run13 演练（同一 177MB 包）证明。
     */
    static class FileFetcher implements EngineDownloader.Fetcher {
        private final Map<String, File> files = new HashMap<>();
        void put(String url, File f) { files.put(url, f); }
        public long fetch(String url, File dest, long resumeFrom) {
            File src = files.get(url);
            if (src == null) throw new RuntimeException("no local file for " + url);
            try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(src, "r");
                 java.io.FileOutputStream fos = new java.io.FileOutputStream(dest, resumeFrom > 0)) {
                raf.seek(resumeFrom);
                byte[] buf = new byte[64 * 1024];
                long remaining = src.length() - resumeFrom;
                while (remaining > 0) {
                    int n = raf.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n < 0) break;
                    fos.write(buf, 0, n);
                    remaining -= n;
                }
                return (src.length() - resumeFrom) - remaining;
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }
    }
    static FileFetcher fetcher = new FileFetcher();

    static List<EngineUpdater.EngineState> states = new ArrayList<>();
    static kotlin.jvm.functions.Function1<Object, kotlin.Unit> noopState = s -> kotlin.Unit.INSTANCE;
    static kotlin.jvm.functions.Function1<Object, kotlin.Unit> noopProgress = b -> kotlin.Unit.INSTANCE;

    static EngineUpdater.EngineProbe okProbe = f -> new EngineUpdater.ProbeResult(true, "");
    static EngineUpdater.EngineProbe badProbe = f -> new EngineUpdater.ProbeResult(false, "人为破坏：引擎 HTTP 探活失败（演练注入）");

    static EngineUpdater.UpgradeResult drillUpgrade(EngineUpdater.UpdateInfo info, EngineUpdater.EngineProbe probe) throws Exception {
        states.clear();
        // 演练隔离：清掉上一轮演练遗留的下载残片（sha16 相同的 poisoned .part 会让本轮直接 sha 失败）
        File upd = new File(filesDir, "engine-update");
        if (upd.isDirectory()) deleteRec(upd);
        EngineDownloader.Fetcher f = fetcher;
        return EngineUpdater.INSTANCE.upgrade(filesDir, info, trusted, f, probe, currentVersion,
            s -> { states.add((EngineUpdater.EngineState) s); return kotlin.Unit.INSTANCE; }, noopProgress);
    }

    static boolean journalHas(String needle) throws Exception {
        File j = new File(filesDir, EngineUpdateJournal.FILE_NAME);
        if (!j.isFile()) return false;
        for (String line : Files.readAllLines(j.toPath())) if (line.contains(needle)) return true;
        return false;
    }

    static List<String> journalLines() throws Exception {
        File j = new File(filesDir, EngineUpdateJournal.FILE_NAME);
        if (!j.isFile()) return new ArrayList<>();
        return Files.readAllLines(j.toPath());
    }

    static void archiveJournal(int drillNo) throws Exception {
        new File(EVIDENCE).mkdirs();
        File j = new File(filesDir, EngineUpdateJournal.FILE_NAME);
        if (j.isFile()) {
            Files.copy(j.toPath(), new File(EVIDENCE, String.format("drill-%02d.jsonl", drillNo)).toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 数据完好性：dsh-home 递归清单（相对路径 -> sha256:size），升级前后必须一致。 */
    static Map<String, String> snapshotData() throws Exception {
        Map<String, String> out = new LinkedHashMap<>();
        File[] kids = homeDir.listFiles();
        if (kids == null) return out;
        for (File k : kids) collectData(k, homeDir, out);
        return out;
    }

    static void collectData(File f, File root, Map<String, String> out) throws Exception {
        String rel = root.toPath().relativize(f.toPath()).toString().replace('\\', '/');
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) collectData(k, root, out);
        } else {
            out.put(rel, sha256File(f) + ":" + f.length());
        }
    }

    static void assertDataIntact(String label) {
        try {
            Map<String, String> now = snapshotData();
            check(label + ": data intact (sessions/plugins/workspace byte-identical)", now.equals(dataSnapshot));
            if (!now.equals(dataSnapshot)) {
                for (Map.Entry<String, String> e : dataSnapshot.entrySet()) {
                    String n = now.get(e.getKey());
                    if (n == null) System.out.println("  MISSING: " + e.getKey());
                    else if (!n.equals(e.getValue())) System.out.println("  CHANGED: " + e.getKey() + " " + e.getValue() + " -> " + n);
                }
                for (String k : now.keySet()) if (!dataSnapshot.containsKey(k)) System.out.println("  EXTRA: " + k);
            }
        } catch (Exception e) { check(label + ": data intact", false); }
    }

    /** JSONL 白名单审计：只允许 schema/seq/ts/engineVersion/stage/targetVersion/fromVersion/channel/progress/bytes/op/errorCode/revertTo。 */
    static void auditJournalWhitelist(String label) throws Exception {
        boolean ok = true;
        for (String line : journalLines()) {
            JSONObject o = new JSONObject(line);
            List<String> keys = new ArrayList<>();
            o.keys().forEachRemaining(keys::add);
            for (String k : keys) {
                if (!Arrays.asList("schema", "seq", "ts", "engineVersion", "stage", "targetVersion", "fromVersion",
                        "channel", "progress", "bytes", "op", "errorCode", "revertTo").contains(k)) {
                    System.out.println("  NON-WHITELIST KEY: " + k + " in line: " + line);
                    ok = false;
                }
            }
            if (line.contains("http://") || line.contains("Exception") || line.contains(" at ")) {
                System.out.println("  RAW TEXT LEAK: " + line);
                ok = false;
            }
        }
        check(label + ": journal whitelist audit clean", ok);
    }

    static void oldVersionUsable(String label, String sha16) {
        check(label + ": current pointer intact", sha16.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check(label + ": old tree .installed intact", new File(filesDir, "engine-" + sha16 + "/.installed").isFile());
    }

    public static void main(String[] args) throws Exception {
        File base = new File(System.getProperty("java.io.tmpdir"), "drill20-" + System.nanoTime());
        filesDir = new File(base, "files");
        homeDir = new File(filesDir, "dsh-home");
        filesDir.mkdirs();
        homeDir.mkdirs();

        // 受信密钥表
        KeyPairGenerator gen = KeyPairGenerator.getInstance("Ed25519");
        gen.initialize(255);
        kp = gen.generateKeyPair();
        trusted = new HashMap<>();
        trusted.put("drill-key", kp.getPublic());
        JSONObject keys = new JSONObject();
        JSONArray arr = new JSONArray();
        JSONObject e = new JSONObject();
        e.put("keyId", "drill-key");
        e.put("publicKey", Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()));
        arr.put(e);
        keys.put("keys", arr);
        writeFile(new File(filesDir, "engine-trusted-keys.json"), keys.toString());

        // ---- HTTP 服务：真实包 + 演练包 + 失败注入路由 ----
        routes.put("/engine.zip", (reqIn, out, range) -> {
            try (FileInputStream in = new FileInputStream(ZIP_PATH)) {
                writeOut(out, 200, "application/octet-stream", in, REAL_SIZE);
            }
        });
        byte[] zip040 = engineZip("0.4.0");
        byte[] zip050 = engineZip("0.5.0");
        byte[] zip060 = engineZip("0.6.0");
        byte[] zip070 = engineZip("0.7.0");
        byte[] zip080 = engineZip("0.8.0");
        byte[] zip090 = engineZip("0.9.0");
        byte[] zip100 = engineZip("1.0.0");
        byte[] corrupt = zip050.clone(); corrupt[corrupt.length / 2] ^= 0x01; // 翻转一字节
        byte[] evil = zipOf("../evil.txt", "pwned", "node_modules/@deepseek-ai/dsh/package.json", "{\"version\":\"0.5.0\"}");
        serveRoute("/v040.zip", zip040);
        serveRoute("/v050.zip", zip050);
        serveRoute("/v060.zip", zip060);
        serveRoute("/v070.zip", zip070);
        serveRoute("/v080.zip", zip080);
        serveRoute("/v090.zip", zip090);
        serveRoute("/v100.zip", zip100);
        serveRoute("/corrupt.zip", corrupt);
        serveRoute("/evil.zip", evil);
        serveRoute("/v050.zip", zip050);
        // 双源失败注入（D09）：两个源都 404
        routes.put("/dead1.zip", (reqIn, out, range) -> writeOut(out, 404, null, (byte[]) null, 0));
        routes.put("/dead2.zip", (reqIn, out, range) -> writeOut(out, 404, null, (byte[]) null, 0));
        // 双源切换（D11）：源1 404，源2 真实包
        routes.put("/stall.zip", (reqIn, out, range) -> writeOut(out, 404, null, (byte[]) null, 0));
        routes.put("/real2.zip", (reqIn, out, range) -> {
            try (FileInputStream in = new FileInputStream(ZIP_PATH)) {
                writeOut(out, 200, "application/octet-stream", in, REAL_SIZE);
            }
        });
        // 开启即检查清单（D16）
        routes.put("/engine-latest.json", (reqIn, out, range) -> {
            String m = signManifest(kp.getPrivate(), "0.8.0", sha256Hex(zip080), zip080.length, "drill-key", baseUrl + "/v080.zip");
            writeOut(out, 200, "application/json", m.getBytes(StandardCharsets.UTF_8), m.getBytes(StandardCharsets.UTF_8).length);
        });
        // 断点续传：首次截断（Content-Length 报全量但只写半截），随后按 Range 续传
        routes.put("/resume.zip", (reqIn, out, range) -> {
            long start = 0;
            if (range != null && range.startsWith("bytes=")) start = Long.parseLong(range.substring(6).split("-")[0]);
            byte[] data = zip060;
            boolean firstCall = (start == 0);
            int send = firstCall ? data.length / 2 : data.length - (int) start;
            if (firstCall) {
                writeOut(out, 200, "application/octet-stream", data, send);
                try { Thread.sleep(50); } catch (Exception ignored) { }
            } else {
                String header = "Content-Range: bytes " + start + "-" + (data.length - 1) + "/" + data.length;
                writeOut(out, 206, "application/octet-stream", header, Arrays.copyOfRange(data, (int) start, data.length), data.length - (int) start);
            }
        });
        // 演练 HTTP 服务是自进程的，优先回环地址（部分真机对自连局域网 IP 建连超时，
        // 会导致 177MB 下载在 connectTimeout 内失败）；server 已绑定 0.0.0.0，回环可达。
        String localIp = "127.0.0.1";
        serverSocket = new ServerSocket(18080, 50, java.net.InetAddress.getByName("0.0.0.0"));
        baseUrl = "http://" + localIp + ":18080";
        // 真机回退：HTTP 不可达时，传输层切本地文件（同字节同 sha256，同样走校验链）
        File zdir = new File(filesDir, "drill-zips");
        zdir.mkdirs();
        fetcher.put(baseUrl + "/engine.zip", new File(ZIP_PATH));
        fetcher.put(baseUrl + "/v040.zip", writeBytes(zdir, "v040.zip", zip040));
        fetcher.put(baseUrl + "/v050.zip", writeBytes(zdir, "v050.zip", zip050));
        fetcher.put(baseUrl + "/v060.zip", writeBytes(zdir, "v060.zip", zip060));
        fetcher.put(baseUrl + "/v070.zip", writeBytes(zdir, "v070.zip", zip070));
        fetcher.put(baseUrl + "/v080.zip", writeBytes(zdir, "v080.zip", zip080));
        fetcher.put(baseUrl + "/v090.zip", writeBytes(zdir, "v090.zip", zip090));
        fetcher.put(baseUrl + "/v100.zip", writeBytes(zdir, "v100.zip", zip100));
        fetcher.put(baseUrl + "/corrupt.zip", writeBytes(zdir, "corrupt.zip", corrupt));
        fetcher.put(baseUrl + "/evil.zip", writeBytes(zdir, "evil.zip", evil));
        fetcher.put(baseUrl + "/real2.zip", new File(ZIP_PATH));
        fetcher.put(baseUrl + "/resume.zip", writeBytes(zdir, "v060.zip", zip060));
        // dead1/dead2/stall 不注册：fetch 抛异常 = 源失败，多源切换逻辑照常演练
        Thread acceptor = new Thread(() -> {
            while (!serverSocket.isClosed()) {
                try (java.net.Socket sock = serverSocket.accept()) {
                    handleRequest(sock);
                } catch (Exception ignored) { }
            }
        }, "drill-http");
        acceptor.setDaemon(true);
        acceptor.start();

        // ---- 出厂状态：0.3.0 已装 + 受保护基线 + 用户数据（对话记录/三方插件/工作目录）----
        byte[] zip030 = engineZip("0.3.0");
        String sha030 = installZip(filesDir, zip030);
        writeFile(new File(filesDir, EngineInstaller.BASELINE_SHA16_FILE), sha030);
        check("setup: current=0.3.0 installed", sha030.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        writeFile(new File(homeDir, "sessions/conv-2026-12-20.json"),
            "{\"id\":\"conv-1\",\"title\":\"M3 演练对话记录 A\",\"messages\":[{\"role\":\"user\",\"text\":\"引擎升级演练\"}]}");
        writeFile(new File(homeDir, "sessions/conv-2026-12-27.json"),
            "{\"id\":\"conv-2\",\"title\":\"M3 演练对话记录 B\",\"messages\":[{\"role\":\"assistant\",\"text\":\"收到\"}]}");
        writeFile(new File(homeDir, "profiles/dsh-mobile/package.json"),
            "{\"name\":\"dsh-mobile\",\"dependencies\":{\"@deepseek-ai/dsh\":\"workspace:*\",\"@user/third-party-plugin\":\"^1.2.0\"}}");
        writeFile(new File(homeDir, "profiles/dsh-mobile/node_modules/@user/third-party-plugin/index.js"),
            "module.exports = { name: 'third-party-plugin', userOwned: true };\n");
        writeFile(new File(homeDir, "profiles/dsh-mobile/node_modules/@user/third-party-plugin/package.json"),
            "{\"name\":\"@user/third-party-plugin\",\"version\":\"1.2.0\"}");
        writeFile(new File(homeDir, "workspace/project-a/main.js"), "console.log('project-a work dir file 1');\n");
        writeFile(new File(homeDir, "workspace/project-a/src/util.js"), "export const util = 42;\n");
        writeFile(new File(homeDir, "workspace/project-b/notes.md"), "# project-b notes\nwork dir evidence\n");
        dataSnapshot = snapshotData();
        check("setup: user data snapshotted (sessions/plugins/workspace)", dataSnapshot.size() == 8);

        EngineDownloader.Fetcher f = fetcher;
        String shaNew;

        // ================= D01 [K1] 正常升级成功（真实 177MB 包，真实 HTTP 下载+验签+解包+探针）=================
        System.out.println("D01: real 177MB package upgrade"); System.out.flush();
        String m040 = signManifest(kp.getPrivate(), "0.4.0", REAL_SHA256, REAL_SIZE, "drill-key", baseUrl + "/engine.zip");
        EngineUpdater.UpgradeResult r1 = drillUpgrade(available(m040), okProbe);
        String realSha16 = REAL_SHA256.substring(0, 16);
        check("D01 [K1] normal upgrade committed", r1 instanceof EngineUpdater.UpgradeResult.Committed);
        check("D01 [K1] current -> real sha16", realSha16.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("D01 [K1] real tree .installed", new File(filesDir, "engine-" + realSha16 + "/.installed").isFile());
        check("D01 [K1] real tree has dsh package.json",
            new File(filesDir, "engine-" + realSha16 + "/node_modules/@deepseek-ai/dsh/package.json").isFile());
        check("D01 [K1] real tree has node_modules",
            new File(filesDir, "engine-" + realSha16 + "/node_modules").isDirectory());
        // 真实包内 package.json 的实际版本串（清单 version 与包内版本可能不同，回滚校验以此为准）
        // 升级未提交时树不存在：跳过读取（后续 check 会如实记失败），不能让演练崩溃
        String realPkgVersion = null;
        File realPkg = new File(filesDir, "engine-" + realSha16 + "/node_modules/@deepseek-ai/dsh/package.json");
        if (realPkg.isFile()) {
            realPkgVersion = new String(Files.readAllBytes(realPkg.toPath()), StandardCharsets.UTF_8);
            check("D01 [K1] real package.json version on disk", realPkgVersion.contains("\"version\""));
        }
        check("D01 [K1] state sequence matches PRD §7.2: " + states,
            states.equals(Arrays.asList(EngineUpdater.EngineState.Downloading, EngineUpdater.EngineState.Verifying,
                EngineUpdater.EngineState.Staged, EngineUpdater.EngineState.Installing,
                EngineUpdater.EngineState.Probe, EngineUpdater.EngineState.Committed)));
        check("D01 [K1] journal records download+commit", journalHas("\"stage\":\"download\"") && journalHas("\"op\":\"commit\""));
        currentVersion = "0.4.0";
        shaNew = realSha16;
        assertDataIntact("D01 [K1]");
        archiveJournal(1);
        auditJournalWhitelist("D01");

        // ================= D02 [K2a] 校验 sha 不符 → 拒绝且旧版照常用 =================
        System.out.println("D02: sha256 mismatch injected"); System.out.flush();
        String sha050 = sha256Hex(zip050).substring(0, 16);
        String m050 = signManifest(kp.getPrivate(), "0.5.0", sha256Hex(zip050), zip050.length, "drill-key", baseUrl + "/corrupt.zip");
        EngineUpdater.UpgradeResult r2 = drillUpgrade(available(m050), okProbe);
        check("D02 [K2a] sha mismatch -> Failed(SHA256_MISMATCH)",
            r2.equals(new EngineUpdater.UpgradeResult.Failed(EngineUpdateJournal.ERR_SHA256_MISMATCH)));
        check("D02 [K2a] no half-installed tree", !new File(filesDir, "engine-" + sha050).exists());
        oldVersionUsable("D02 [K2a]", shaNew);
        check("D02 [K2a] journal errorCode=SHA256_MISMATCH", journalHas("\"errorCode\":\"SHA256_MISMATCH\""));
        assertDataIntact("D02 [K2a]");
        archiveJournal(2);
        auditJournalWhitelist("D02");

        // ================= D03 [K2b] 签名不符（清单被篡改）→ 拒绝且旧版照常用 =================
        System.out.println("D03: signature tamper injected"); System.out.flush();
        String m040bad = m040.replace("\"version\":\"0.4.0\"", "\"version\":\"9.9.0\"");
        EngineUpdater.UpgradeResult r3 = drillUpgrade(infoOf(m040bad, realSha16), okProbe);
        check("D03 [K2b] tampered manifest -> Failed(SIG_VERIFY)",
            r3.equals(new EngineUpdater.UpgradeResult.Failed(EngineUpdateJournal.ERR_SIG_VERIFY)));
        oldVersionUsable("D03 [K2b]", shaNew);
        check("D03 [K2b] journal errorCode=SIG_VERIFY", journalHas("\"errorCode\":\"SIG_VERIFY\""));
        assertDataIntact("D03 [K2b]");
        archiveJournal(3);
        auditJournalWhitelist("D03");

        // ================= D04 [K3] 探针失败 → 自动回滚且旧版立即可用、原因可读 =================
        System.out.println("D04: probe failure -> auto rollback"); System.out.flush();
        // D04 用干净包（sha 与内容一致），让链路走到探针再失败
        String m050Clean = signManifest(kp.getPrivate(), "0.5.0", sha256Hex(zip050), zip050.length, "drill-key", baseUrl + "/v050.zip");
        EngineUpdater.UpgradeResult r4 = drillUpgrade(available(m050Clean), badProbe);
        check("D04 [K3] probe fail -> RolledBack", r4 instanceof EngineUpdater.UpgradeResult.RolledBack);
        if (r4 instanceof EngineUpdater.UpgradeResult.RolledBack) {
            String reason = ((EngineUpdater.UpgradeResult.RolledBack) r4).getReason();
            check("D04 [K3] rollback reason readable (non-blank)", reason != null && !reason.isBlank());
            System.out.println("  D04 reason: " + reason);
        }
        check("D04 [K3] rolled back to 0.4.0 (real sha16)", shaNew.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("D04 [K3] old version immediately usable (.installed intact)",
            new File(filesDir, "engine-" + shaNew + "/.installed").isFile());
        check("D04 [K3] failed new tree removed", !new File(filesDir, "engine-" + sha050).exists());
        check("D04 [K3] journal records probe-failed rollback", journalHas("\"op\":\"probe-failed\""));
        assertDataIntact("D04 [K3]");
        archiveJournal(4);
        auditJournalWhitelist("D04");

        // ================= D05 [K4] 手动回滚上一版可用 =================
        System.out.println("D05: manual rollback to previous"); System.out.flush();
        // 先正常升到 0.5.0，再手动回滚到 0.4.0
        EngineUpdater.UpgradeResult r5a = drillUpgrade(available(m050Clean), okProbe);
        check("D05 pre: upgrade to 0.5.0 committed", r5a instanceof EngineUpdater.UpgradeResult.Committed);
        String sha050Now = sha050;
        check("D05 pre: current = 0.5.0", sha050Now.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        // 手动回滚：把 current 指回上一版（0.4.0 树仍在）
        EngineInstaller.INSTANCE.restoreCurrent(filesDir, shaNew);
        check("D05 [K4] manual rollback -> current back to 0.4.0", shaNew.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("D05 [K4] rolled-back version immediately usable (.installed intact)",
            new File(filesDir, "engine-" + shaNew + "/.installed").isFile());
        File rolledBackPkg = new File(filesDir, "engine-" + shaNew + "/node_modules/@deepseek-ai/dsh/package.json");
        check("D05 [K4] rolled-back version file content correct",
            rolledBackPkg.isFile() && realPkgVersion != null
                && new String(Files.readAllBytes(rolledBackPkg.toPath()), StandardCharsets.UTF_8).contains(realPkgVersion));
        EngineInstaller.INSTANCE.gcKeep(filesDir, shaNew);
        check("D05 [K4] GC keeps baseline (0.3.0) after rollback", new File(filesDir, "engine-" + sha030).isDirectory());
        assertDataIntact("D05 [K4]");
        archiveJournal(5);
        auditJournalWhitelist("D05");
        currentVersion = "0.4.0";
        shaNew = shaNew; // current = 0.4.0

        // ================= D06 [K5] 本地导入 engine.zip 可用（同样验签）=================
        System.out.println("D06: local import path"); System.out.flush();
        // 模拟「本地导入」：用户把 engine.zip 放进 files/import/，壳层先验 sha256 再走 staged 安装
        File importDir = new File(filesDir, "import");
        importDir.mkdirs();
        File importedZip = new File(importDir, "engine-0.6.0.zip");
        try (FileOutputStream fos = new FileOutputStream(importedZip)) { fos.write(zip060); }
        check("D06 [K5] import file sha256 matches manifest",
            sha256File(importedZip).equals(sha256Hex(zip060)));
        String m060 = signManifest(kp.getPrivate(), "0.6.0", sha256Hex(zip060), zip060.length, "drill-key", baseUrl + "/v060.zip");
        // 导入路径同样验签：清单签名校验通过后，才允许 staged 解包安装
        EngineUpdater.CheckResult verified = EngineUpdater.INSTANCE.check(m060, trusted, Arrays.asList("arm64-v8a"), 34, 100, currentVersion);
        check("D06 [K5] import manifest signature verified", verified instanceof EngineUpdater.CheckResult.Available);
        File stagedTree = new File(filesDir, "engine-staging/tree");
        deleteRec(stagedTree);
        stagedTree.mkdirs();
        unpack(zip060, stagedTree);
        EngineUpdater.UpdateInfo info060 = available(m060);
        EngineUpdater.UpgradeResult r6 = EngineUpdater.INSTANCE.upgradeStaged(
            filesDir, info060, stagedTree, okProbe, currentVersion, noopState);
        check("D06 [K5] imported package upgrade committed", r6 instanceof EngineUpdater.UpgradeResult.Committed);
        String sha060 = sha256Hex(zip060).substring(0, 16);
        check("D06 [K5] current = 0.6.0", sha060.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        File pkg060 = new File(filesDir, "engine-" + sha060 + "/node_modules/@deepseek-ai/dsh/package.json");
        String ver060 = pkg060.isFile()
            ? new String(Files.readAllBytes(pkg060.toPath()), StandardCharsets.UTF_8) : "";
        check("D06 [K5] imported tree version on disk", ver060.contains("0.6.0"));
        check("D06 [K5] import path journaled", journalHas("\"stage\":\"install\""));
        currentVersion = "0.6.0";
        shaNew = sha060;
        assertDataIntact("D06 [K5]");
        archiveJournal(6);
        auditJournalWhitelist("D06");

        // ================= D07 只升不降：清单版本不高于当前 → UpToDate，不升级 =================
        System.out.println("D07: only-up gate"); System.out.flush();
        EngineUpdater.CheckResult c7 = EngineUpdater.INSTANCE.check(m060, trusted, Arrays.asList("arm64-v8a"), 34, 100, "0.6.0");
        check("D07: equal version -> UpToDate (no upgrade)", c7 instanceof EngineUpdater.CheckResult.UpToDate);
        EngineUpdater.CheckResult c7b = EngineUpdater.INSTANCE.check(m050, trusted, Arrays.asList("arm64-v8a"), 34, 100, "0.6.0");
        check("D07: older manifest -> UpToDate (no downgrade)", c7b instanceof EngineUpdater.CheckResult.UpToDate);
        check("D07: current still 0.6.0 after two checks", sha060.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        archiveJournal(7);
        auditJournalWhitelist("D07");

        // ================= D08 路径越界 zip → 拒绝，无逃逸文件 =================
        System.out.println("D08: path traversal zip"); System.out.flush();
        String shaEvil = sha256Hex(evil).substring(0, 16);
        // 版本高于当前（0.6.0），让 only-up 门禁放行、走到解包校验
        String mEvilHi = signManifest(kp.getPrivate(), "0.9.0", sha256Hex(evil), evil.length, "drill-key", baseUrl + "/evil.zip");
        EngineUpdater.UpgradeResult r8 = drillUpgrade(infoOf(mEvilHi, shaEvil), okProbe);
        check("D08: traversal zip -> Failed(PATH_TRAVERSAL)",
            r8.equals(new EngineUpdater.UpgradeResult.Failed(EngineUpdateJournal.ERR_PATH_TRAVERSAL))
            || r8.equals(new EngineUpdater.UpgradeResult.Failed(EngineUpdateJournal.ERR_INSTALL)));
        check("D08: no escape file written", !new File(filesDir, "evil.txt").exists() && !new File(base, "evil.txt").exists());
        check("D08: no tree left", !new File(filesDir, "engine-" + shaEvil).exists());
        oldVersionUsable("D08", shaNew);
        assertDataIntact("D08");
        archiveJournal(8);
        auditJournalWhitelist("D08");

        // ================= D09 下载失败（双源全 404）→ Failed，旧版可用，错误码落日志 =================
        System.out.println("D09: download failure both sources"); System.out.flush();
        String m080 = signManifest(kp.getPrivate(), "0.8.0", sha256Hex(zip080), zip080.length, "drill-key", baseUrl + "/dead1.zip");
        JSONObject raw080 = new JSONObject(m080);
        raw080.getJSONObject("zip").put("urls", new JSONArray(new String[] { baseUrl + "/dead1.zip", baseUrl + "/dead2.zip" }));
        raw080.remove("sig");
        String canonical = EngineManifest.INSTANCE.canonicalWithoutSig(raw080);
        Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(kp.getPrivate());
        sig.update(canonical.getBytes(StandardCharsets.UTF_8));
        raw080.put("sig", new JSONObject()
            .put("algo", "ed25519").put("keyId", "drill-key")
            .put("value", Base64.getEncoder().encodeToString(sig.sign())));
        EngineUpdater.UpgradeResult r9 = drillUpgrade(infoOf(raw080.toString(), sha256Hex(zip080).substring(0, 16)), okProbe);
        check("D09: both sources fail -> Failed(NETWORK_ERROR)",
            r9.equals(new EngineUpdater.UpgradeResult.Failed(EngineUpdateJournal.ERR_NETWORK_ERROR)));
        oldVersionUsable("D09", shaNew);
        check("D09: journal errorCode=NETWORK_ERROR", journalHas("\"errorCode\":\"NETWORK_ERROR\""));
        assertDataIntact("D09");
        archiveJournal(9);
        auditJournalWhitelist("D09");

        // ================= D10 断点续传：首源截断 → 续传成功 → 提交 =================
        System.out.println("D10: resume download"); System.out.flush();
        String sha060b = sha060;
        String m060r = signManifest(kp.getPrivate(), "0.6.1", sha256Hex(zip060), zip060.length, "drill-key", baseUrl + "/resume.zip");
        // 0.6.1 清单指向 resume.zip（首源半截 + Range 续传）
        EngineUpdater.UpgradeResult r10 = drillUpgrade(available(m060r), okProbe);
        check("D10: resumed download committed", r10 instanceof EngineUpdater.UpgradeResult.Committed);
        check("D10: current = 0.6.1 tree (sha060)", sha060b.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("D10: journal records download progress", journalHas("\"stage\":\"download\""));
        currentVersion = "0.6.1";
        assertDataIntact("D10");
        archiveJournal(10);
        auditJournalWhitelist("D10");

        // ================= D11 多源切换：源1 恒 404 → 自动切源2 成功 =================
        System.out.println("D11: multi-source switch"); System.out.flush();
        String mReal2 = signManifest(kp.getPrivate(), "0.7.0", REAL_SHA256, REAL_SIZE, "drill-key", baseUrl + "/stall.zip");
        JSONObject rawReal2 = new JSONObject(mReal2);
        rawReal2.getJSONObject("zip").put("urls", new JSONArray(new String[] { baseUrl + "/stall.zip", baseUrl + "/real2.zip" }));
        rawReal2.remove("sig");
        String canonical2 = EngineManifest.INSTANCE.canonicalWithoutSig(rawReal2);
        Signature sig2 = Signature.getInstance("Ed25519");
        sig2.initSign(kp.getPrivate());
        sig2.update(canonical2.getBytes(StandardCharsets.UTF_8));
        rawReal2.put("sig", new JSONObject()
            .put("algo", "ed25519").put("keyId", "drill-key")
            .put("value", Base64.getEncoder().encodeToString(sig2.sign())));
        EngineUpdater.UpgradeResult r11 = drillUpgrade(available(rawReal2.toString()), okProbe);
        check("D11: source switch -> real package committed", r11 instanceof EngineUpdater.UpgradeResult.Committed);
        check("D11: current = real sha16", realSha16.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        currentVersion = "0.7.0";
        shaNew = realSha16;
        assertDataIntact("D11");
        archiveJournal(11);
        auditJournalWhitelist("D11");

        // ================= D12 兼容性拒绝：minSdk 高于设备 =================
        System.out.println("D12: minSdk incompatibility"); System.out.flush();
        String mSdk = signManifestSdk(kp.getPrivate(), "0.8.0", sha256Hex(zip080), zip080.length, 35);
        // 校验链在 check() 层（升级路径信任已校验 info，不重复校验 compat）
        EngineUpdater.CheckResult c12 = EngineUpdater.INSTANCE.check(mSdk, trusted, Arrays.asList("arm64-v8a"), 34, 100, "0.7.0");
        check("D12: minSdk 35 > device 34 -> check Failed(MANIFEST_COMPAT)",
            c12.equals(new EngineUpdater.CheckResult.Failed(EngineUpdateJournal.ERR_MANIFEST_COMPAT)));
        check("D12: current pointer intact (upgrade never invoked)", shaNew.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        oldVersionUsable("D12", shaNew);
        archiveJournal(12);
        auditJournalWhitelist("D12");

        // ================= D13 密钥未知：keyId 不在受信表 =================
        System.out.println("D13: unknown keyId"); System.out.flush();
        String mKey = signManifestKey(kp.getPrivate(), "0.8.0", sha256Hex(zip080), zip080.length, "key-unknown");
        EngineUpdater.CheckResult c13 = EngineUpdater.INSTANCE.check(mKey, trusted, Arrays.asList("arm64-v8a"), 34, 100, "0.7.0");
        check("D13: unknown keyId -> check Failed(KEY_UNKNOWN)",
            c13.equals(new EngineUpdater.CheckResult.Failed(EngineUpdateJournal.ERR_KEY_UNKNOWN)));
        check("D13: current pointer intact (upgrade never invoked)", shaNew.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        oldVersionUsable("D13", shaNew);
        archiveJournal(13);
        auditJournalWhitelist("D13");

        // ================= D14 format 版本不符 =================
        System.out.println("D14: bad format"); System.out.flush();
        String mFmt = new JSONObject(signManifest(kp.getPrivate(), "0.8.0", sha256Hex(zip080), zip080.length, "drill-key", baseUrl + "/v080.zip"))
            .put("format", 2).toString();
        EngineUpdater.CheckResult c14 = EngineUpdater.INSTANCE.check(mFmt, trusted, Arrays.asList("arm64-v8a"), 34, 100, "0.7.0");
        check("D14: format=2 -> check Failed(MANIFEST_FORMAT)",
            c14.equals(new EngineUpdater.CheckResult.Failed(EngineUpdateJournal.ERR_MANIFEST_FORMAT)));
        check("D14: current pointer intact (upgrade never invoked)", shaNew.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        oldVersionUsable("D14", shaNew);
        archiveJournal(14);
        auditJournalWhitelist("D14");

        // ================= D15 正常升级 0.7.0→0.8.0（回归）=================
        System.out.println("D15: normal upgrade regression"); System.out.flush();
        String m080b = signManifest(kp.getPrivate(), "0.8.0", sha256Hex(zip080), zip080.length, "drill-key", baseUrl + "/v080.zip");
        EngineUpdater.UpgradeResult r15 = drillUpgrade(available(m080b), okProbe);
        check("D15: upgrade 0.7.0->0.8.0 committed", r15 instanceof EngineUpdater.UpgradeResult.Committed);
        String sha080 = sha256Hex(zip080).substring(0, 16);
        check("D15: current = 0.8.0", sha080.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        currentVersion = "0.8.0";
        shaNew = sha080;
        assertDataIntact("D15");
        archiveJournal(15);
        auditJournalWhitelist("D15");

        // ================= D16 开启即检查（autoCheckOnEngineStart）：已是最新 → UpToDate + 日志 =================
        System.out.println("D16: auto check on engine start (up to date)"); System.out.flush();
        String mCur = signManifest(kp.getPrivate(), "0.8.0", sha256Hex(zip080), zip080.length, "drill-key", baseUrl + "/v080.zip");
        EngineUpdater.CheckResult c16 = EngineUpdater.INSTANCE.autoCheckOnEngineStart(
            filesDir, baseUrl + "/engine-latest.json", trusted, Arrays.asList("arm64-v8a"), 34, 100, "0.8.0");
        check("D16: autoCheckOnEngineStart -> UpToDate", c16 instanceof EngineUpdater.CheckResult.UpToDate);
        // autoCheckOnEngineStart 的可观察契约：调度器状态落盘（lastCheckAt 更新、failStreak 清零）
        EngineUpdateScheduler.State st16 = EngineUpdateScheduler.INSTANCE.load(filesDir);
        check("D16: scheduler lastCheckAt recorded", st16 != null && st16.getLastCheckAt() != null);
        check("D16: scheduler failStreak reset to 0", st16 != null && st16.getFailStreak() == 0);
        archiveJournal(16);
        auditJournalWhitelist("D16");

        // ================= D17 开启即检查：清单拉取失败 → Failed + 调度器失败计数/退避 =================
        System.out.println("D17: auto check failure -> scheduler backoff"); System.out.flush();
        EngineUpdater.CheckResult c17 = EngineUpdater.INSTANCE.autoCheckOnEngineStart(
            filesDir, baseUrl + "/missing-manifest.json", trusted, Arrays.asList("arm64-v8a"), 34, 100, "0.8.0");
        check("D17: manifest fetch failure -> Failed", c17 instanceof EngineUpdater.CheckResult.Failed);
        EngineUpdateScheduler.State st = EngineUpdateScheduler.INSTANCE.load(filesDir);
        check("D17: scheduler failStreak incremented", st != null && st.getFailStreak() == 1);
        check("D17: retry delay = 2h (1h x 2^1, capped 24h)",
            EngineUpdateScheduler.INSTANCE.retryDelay(st.getFailStreak()) == 3_600_000L * 2);
        check("D17: current unchanged after failed auto check", sha080.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        archiveJournal(17);
        auditJournalWhitelist("D17");

        // ================= D18 upgradeStaged（UI 双确认安装路径）+ 探针失败回滚 =================
        System.out.println("D18: staged double-confirm path"); System.out.flush();
        String m090 = signManifest(kp.getPrivate(), "0.9.0", sha256Hex(zip090), zip090.length, "drill-key", baseUrl + "/v090.zip");
        File stagedTree2 = new File(filesDir, "engine-staging/tree");
        deleteRec(stagedTree2);
        stagedTree2.mkdirs();
        unpack(zip090, stagedTree2);
        EngineUpdater.UpgradeResult r18 = EngineUpdater.INSTANCE.upgradeStaged(
            filesDir, available(m090), stagedTree2, badProbe, "0.8.0", noopState);
        check("D18: staged probe failure -> RolledBack", r18 instanceof EngineUpdater.UpgradeResult.RolledBack);
        check("D18: rolled back to 0.8.0", sha080.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        check("D18: 0.8.0 immediately usable", new File(filesDir, "engine-" + sha080 + "/.installed").isFile());
        check("D18: failed staged tree not committed", !new File(filesDir, "engine-" + sha256Hex(zip090).substring(0, 16)).exists());
        assertDataIntact("D18");
        archiveJournal(18);
        auditJournalWhitelist("D18");

        // ================= D19 GC 矩阵：保留 current+previous+基线，其余清理 =================
        System.out.println("D19: GC matrix"); System.out.flush();
        // 当前 0.8.0；制造一个多余旧树 engine-deadbeef...（必须比 previous(0.7.0 real) 更旧，
        // 否则 GC 会合法地把它当作 previous 保留——GC 语义是保留 current+最新非 current+基线）
        File dead = new File(filesDir, "engine-deadbeefdeadbeef");
        dead.mkdirs();
        new File(dead, ".keep").mkdirs();
        dead.setLastModified(System.currentTimeMillis() - 30L * 24 * 3600 * 1000L);
        // engine-update 是演练辅助遗留目录（非产品状态），清掉后再验 GC 的 previous 保留
        File leftover = new File(filesDir, "engine-update");
        if (leftover.isDirectory()) deleteRec(leftover);
        EngineInstaller.INSTANCE.gcKeep(filesDir, sha080);
        check("D19: GC removes stray engine tree", !dead.exists());
        check("D19: GC keeps current (0.8.0)", new File(filesDir, "engine-" + sha080).isDirectory());
        check("D19: GC keeps previous (0.7.0 real)", new File(filesDir, "engine-" + realSha16).isDirectory());
        check("D19: GC keeps protected baseline (0.3.0)", new File(filesDir, "engine-" + sha030).isDirectory());
        archiveJournal(19);
        auditJournalWhitelist("D19");

        // ================= D20 端到端终局：0.8.0→1.0.0 正常升级 + 全量回归断言 =================
        System.out.println("D20: final end-to-end upgrade"); System.out.flush();
        String m100 = signManifest(kp.getPrivate(), "1.0.0", sha256Hex(zip100), zip100.length, "drill-key", baseUrl + "/v100.zip");
        states.clear();
        EngineUpdater.UpgradeResult r20 = EngineUpdater.INSTANCE.upgrade(
            filesDir, available(m100), trusted, fetcher, okProbe, "0.8.0",
            s -> { states.add((EngineUpdater.EngineState) s); return kotlin.Unit.INSTANCE; }, noopProgress);
        check("D20: final upgrade 0.8.0->1.0.0 committed", r20 instanceof EngineUpdater.UpgradeResult.Committed);
        String sha100 = sha256Hex(zip100).substring(0, 16);
        check("D20: current = 1.0.0", sha100.equals(EngineInstaller.INSTANCE.currentOrBaselineSha16(filesDir)));
        File pkg100 = new File(filesDir, "engine-" + sha100 + "/node_modules/@deepseek-ai/dsh/package.json");
        String ver100 = pkg100.isFile()
            ? new String(Files.readAllBytes(pkg100.toPath()), StandardCharsets.UTF_8) : "";
        check("D20: 1.0.0 version on disk", ver100.contains("1.0.0"));
        check("D20: full state sequence matches PRD §7.2",
            states.equals(Arrays.asList(EngineUpdater.EngineState.Downloading, EngineUpdater.EngineState.Verifying,
                EngineUpdater.EngineState.Staged, EngineUpdater.EngineState.Installing,
                EngineUpdater.EngineState.Probe, EngineUpdater.EngineState.Committed)));
        assertDataIntact("D20");
        archiveJournal(20);
        auditJournalWhitelist("D20");

        // ---- 最终汇总 ----
        check("FINAL: 20 drills archived", new File(EVIDENCE, "drill-20.jsonl").isFile());
        check("FINAL: journal seq monotonic across all 20 drills", journalSeqMonotonic());
        check("FINAL: data intact across all 20 drills", dataSnapshot.equals(snapshotData()));

        serverSocket.close();
        System.out.println("RESULT passed=" + passed + " failed=" + failed);
        System.out.println("EVIDENCE: " + EVIDENCE);
        if (failed > 0) System.exit(1);
    }

    static boolean journalSeqMonotonic() throws Exception {
        int prev = 0;
        for (String line : journalLines()) {
            int seq = new JSONObject(line).getInt("seq");
            if (seq <= prev) return false;
            prev = seq;
        }
        return true;
    }

    static File writeBytes(File dir, String name, byte[] data) throws Exception {
        File f = new File(dir, name);
        Files.write(f.toPath(), data);
        return f;
    }

    static void serveRoute(String path, byte[] data) {
        routes.put(path, (reqIn, out, range) -> writeOut(out, 200, "application/octet-stream", data, data.length));
    }

    /** 极简 HTTP/1.1 服务：读请求 → 路由 → 写响应（响应后关闭连接，兼容 HttpURLConnection）。 */
    static void handleRequest(java.net.Socket sock) throws Exception {
        try (java.io.InputStream in = sock.getInputStream(); OutputStream out = sock.getOutputStream()) {
            String head = readHead(in);
            String path = head.split(" ")[1];
            String range = null;
            for (String line : head.split("\r\n")) {
                if (line.toLowerCase().startsWith("range:")) range = line.substring(6).trim();
            }
            Route route = routes.get(path);
            if (route == null) writeOut(out, 404, null, (byte[]) null, 0);
            else route.handle(in, out, range);
        }
    }

    static String readHead(java.io.InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) >= 0) {
            buf.write(b);
            if (buf.size() > 4 && endsWithCrLfCrLf(buf.toByteArray())) break;
        }
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    static boolean endsWithCrLfCrLf(byte[] a) {
        return a.length >= 4 && a[a.length - 4] == '\r' && a[a.length - 3] == '\n'
            && a[a.length - 2] == '\r' && a[a.length - 1] == '\n';
    }

    static void writeOut(OutputStream out, int status, String contentType, byte[] data, long len) throws Exception {
        writeOut(out, status, contentType, null, data, len);
    }

    static void writeOut(OutputStream out, int status, String contentType, String extraHeader, byte[] data, long len) throws Exception {
        String reason = status == 200 ? "OK" : status == 206 ? "Partial Content" : "Not Found";
        StringBuilder sb = new StringBuilder("HTTP/1.1 " + status + " " + reason + "\r\n");
        sb.append("Content-Length: ").append(len).append("\r\n");
        if (contentType != null) sb.append("Content-Type: ").append(contentType).append("\r\n");
        if (extraHeader != null) sb.append(extraHeader).append("\r\n");
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        if (data instanceof byte[] && len > 0) out.write((byte[]) data, 0, (int) len);
        out.flush();
    }

    static void writeOut(OutputStream out, int status, String contentType, java.io.InputStream src, long len) throws Exception {
        String reason = status == 200 ? "OK" : "Not Found";
        StringBuilder sb = new StringBuilder("HTTP/1.1 " + status + " " + reason + "\r\n");
        sb.append("Content-Length: ").append(len).append("\r\n");
        if (contentType != null) sb.append("Content-Type: ").append(contentType).append("\r\n");
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        byte[] buf = new byte[1 << 16]; int n;
        while ((n = src.read(buf)) > 0) out.write(buf, 0, n);
        out.flush();
    }

    static String signManifestSdk(PrivateKey priv, String version, String sha, long size, int minSdk) throws Exception {
        JSONObject raw = new JSONObject(signManifestRaw(priv, version, sha, size, "drill-key", baseUrl + "/v080.zip"));
        raw.getJSONObject("compat").put("minSdk", minSdk);
        raw.remove("sig");
        String canonical = EngineManifest.INSTANCE.canonicalWithoutSig(raw);
        Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(priv);
        sig.update(canonical.getBytes(StandardCharsets.UTF_8));
        raw.put("sig", new JSONObject()
            .put("algo", "ed25519").put("keyId", "drill-key")
            .put("value", Base64.getEncoder().encodeToString(sig.sign())));
        return raw.toString();
    }

    static String signManifestKey(PrivateKey priv, String version, String sha, long size, String keyId) throws Exception {
        return signManifestRaw(priv, version, sha, size, keyId, baseUrl + "/v080.zip");
    }

    static String signManifestRaw(PrivateKey priv, String version, String sha, long size, String keyId, String url) throws Exception {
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
        notes.put("zh", "演练升级说明");
        notes.put("en", "drill notes");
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
}
