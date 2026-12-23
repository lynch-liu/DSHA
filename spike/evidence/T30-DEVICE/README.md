# T30-DEVICE · VERIFY dlopen 矩阵真机复跑（OnePlus 7T Pro）

**任务**：t30 VERIFY dlopen 矩阵真机收尾（队长 m01048 授权：真机 d25353bb OnePlus 7T Pro，t103-test.apk 已装已验哈希）
**执行**：native2 **日期**：2026-12-23 **环境**：真机 arm64（非模拟器、无翻译层）

## 〇、设备与产物

| 项 | 值 |
| --- | --- |
| 设备 | d25353bb OnePlus 7T Pro（HD1913），Android 12 / API 31，`ro.product.cpu.abi=arm64-v8a`，kernel 4.14.180-perf+ |
| SELinux | 生效（logcat `avc: granted { execute }` for libnode/libc++ in app data dir） |
| libnode.so | t10 重链产物 sha256 `4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f`（138,701,472 B，无 DT_NEEDED liblog） |
| libc++_shared.so | NDK r30 `7466ed09…`（9,485,032 B） |
| engine.zip | t10 产物 `22ada28d0f500f2b…`（24,108,644 B，3260 条目） |
| APK | t103-test.apk（24,167,154 B sha256 `3590780f…`）——设备侧 base.apk 拉回比对**逐字节一致** |

## 一、dlopen_runner（生产语义入口，本卡新建）

`repo/spike/tools/t30-device/dlopen_runner.c`（NDK r30 clang `--target=aarch64-linux-android26` 编出 8,392 B PIE）：
dlopen libnode.so（RTLD_NOW，路径形式）→ dlsym `_ZN4node5StartEiPPc` → node::Start(argc,argv)。
生产形态 = APK 里 Java 不直接链 libnode，走 dlopen-by-path（与 t103 壳 verify_dlopen 同语义）。

### 1.1 libnode dlopen + node::Start（真机）

```
preloaded /data/local/tmp/t30-device/libc++_shared.so -> 0x…
dlopened libnode.so -> 0x…
node::Start resolved -> 0x…, calling with argc=2
HELLO_FROM_NODE / STDERR_LINE（脚本输出正常，双流都在）
node::Start returned rc=0        RC=0
```
- **libc++ 预加载 RTLD_GLOBAL 是必需项**（同模拟器口径：RTLD_LOCAL 会让 libnode 的 DT_NEEDED 解析不到）。
- **无 shim 口径**（`DLOPEN_NOSHIM=1`，纯 DT_NEEDED 解析）也 PASS：t10 libnode 无 DT_NEEDED liblog，真机进程自带 liblog（framework 已映射），无需 t103log shim 即可 dlopen——与 t103 壳注释一致。
- RUNTIME_ENV（dlopen 语义下）：`version v24.22.3 / modules 137 / napi 10 / v8 13.6.233.17-node.63 / uv 1.52.1 / arch arm64 / platform android / osMachine aarch64 / osRelease 4.14.180-perf+ / glibcVersionRuntime null`（bionic 无 glibc 字段，null 正确）。

### 1.2 node:sqlite（真机，dlopen 语义）

```
SQLITE_BUILTIN_OK {"module":"node:sqlite","exports":["DatabaseSync","Session","StatementSync","backup","constants"],
"sqliteVersion":"3.54.1","insertedChanges":1,"row":{"id":1,"value":"android-arm64-real"},
"arch":"arm64","platform":"android"}     RC=0
```
**node:sqlite 在真机 arm64 dlopen 口径下可用**（内存库建表/插入/读回全通）。

### 1.3 原生模块矩阵（真机，生产 payload 口径）

staging = engine.zip 解包出的 node_modules 子集（node-pty/sharp/koffi/sherpa-onnx-node，JS-only）：

| 模块 | 结果 | 机理 |
| --- | --- | --- |
| node-pty（stock require） | **FAIL** `Cannot find module './prebuilds/android-arm64/pty.node'` | 生产 payload 不带 prebuilds（上游包 prebuilds 目录未进精简树） |
| node-pty（已发布 linux-arm64 prebuild 改名直 dlopen） | **FAIL `ERR_DLOPEN_FAILED`** `library "libutil.so.1" not found` | glibc 依赖（libutil/libstdc++/libgcc_s/ld-linux）在 bionic 不存在——ERR_DLOPEN_FAILED 签名真机复验成立 |
| sharp（stock require） | **FAIL** `Cannot find module 'detect-libc'` | 精简树缺依赖链 + 无 linux-arm64 原生件 |
| koffi | **FAIL** `Cannot find module './src/koffi/index.cjs'` | 包内无原生产物（src 缺失） |
| sherpa-onnx-node | **FAIL** `Could not find sherpa-onnx-node` | 包内仅 win-x64 二进制，android-arm64 包不在 |
| hello-addon.node（t10 构建，DT_NEEDED libnode+liblogshim+libc++_shared） | **PASS**（liblogshim.so 在 dlopen 路径时）dlopen OK、`hello` 可调用、rc=0 | N-API 导出真机可用；liblogshim 缺失时 ERR_DLOPEN_FAILED（"library liblogshim.so not found"）——shim 依赖在真机同样成立 |

**结论**：生产 payload（JS-only 引擎 zip）真机上**没有任何可直接 dlopen 的第三方原生模块**；ERR_DLOPEN_FAILED 复验 = glibc prebuild 依赖缺失（与模拟器口径一致，真机无翻译层掩盖）。原生模块真机可用性 = M1 移植项（S-2 真机缺口的一部分）。

### 1.4 t103 APK 全流程（真机，install→boot verify）

复跑 t103-install 协议（install 模式解包 engine.zip → `files/engine-22ada28d0f500f2b` → current+symlink；native libs 入版本目录；boot 模式）：

```
I T103 : mode=boot
I T103 : read_current DEBUG: len=16 raw=[32326164613238643066353030663262]
I T103 : BOOT: current=22ada28d0f500f2b dir exists
I T103 : BOOT: symlink consistent -> engine-engine-22ada28d0f500f2b
I T103 : PRELOAD t103log ok=0x… dlsym(default)=0x… dlsym(self)=0x…
I T103 : VERIFY PASS: resolved=/data/user/0/com.dsh.t103/files/engine/libnode.so
I T103 : BOOT: VERIFY PASS sha=22ada28d0f500f2b
```
**T103-INSTALL-DEVICE VERIFY PASS**：真机上 APK lib/ 通道（libt103inst/libt103log）+ app-private 目录 libnode dlopen 全链路通，SELinux 放行执行。install→boot 全流程在真机闭合（模拟器口径 T103-INSTALL 的真机对版）。

## 二、判定

**t30 VERIFY dlopen 矩阵（真机复跑）= Go（功能口径）**：
- libnode dlopen + node::Start + node:sqlite 全通（真机 arm64，无翻译层）；
- 原生模块矩阵如实记录：生产 payload 无第三方原生件，ERR_DLOPEN_FAILED 复验成立（glibc prebuild 依赖）；
- t103 APK install→boot verify 真机 PASS。

**未闭合（诚实口径）**：第三方原生模块真机可用性（需 M1 移植/预构建 android-arm64）；APK 内 WebView 加载引擎 dist 的端到端（S-1 口径，非本卡）；16KB 页对齐（本机 4KB，页对齐真机验证归 16KB 设备）。

## 三、工具与复跑

- 工具：`repo/spike/tools/t30-device/`（dlopen_runner.c/.exe、native-matrix.js、sqlite-check.js、addon-smoke.js、prebuild-probe.js）
- 复跑：adb -s d25353bb；staging `/data/local/tmp/t30-device/`（libnode/libc++/probes/hello-addon.node）；t103 协议见 `repo/spike/tools/t103-install/run.ps1`（真机 arm64 分支）
- 本卡未 commit（队长集成）；历史证据只追加（T30-DEVICE 为新目录）。
