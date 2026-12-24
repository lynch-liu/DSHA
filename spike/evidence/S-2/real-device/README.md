# S-2 真机 VERIFY（OnePlus 7T Pro）· t26 正式复跑

**任务**：t26 — t30 S-2 真机 VERIFY：dlopen 矩阵在 OnePlus 7T Pro 复跑
**执行**：native2 **日期**：2026-12-23 21:55–22:01 **设备**：d25353bb OnePlus 7T Pro（HD1913）
**与模拟器口径区分**：本目录 `S-2/real-device/`；模拟器证据在 `S-2-EMU/`（不混记）。

## 一、环境（env-raw.txt 实测）

| 项 | 值 |
| --- | --- |
| 设备 | OnePlus 7T Pro（HD1913），Android 12 / API 31 |
| ABI | `ro.product.cpu.abi=arm64-v8a`（abilist: arm64-v8a, armeabi-v7a, armeabi） |
| security_patch | 2022-12-05；`ro.dalvik.vm.native.bridge`=无（真机无翻译层） |
| SELinux | Enforcing（t30 实测 logcat avc granted 放行 libnode/libc++ 执行） |
| 产物 | libnode.so = t10 重链 sha256 `4673235487491a431ddc42dbd9f98503c16c50b14983194b0df944d2f47bfb5f`；engine.zip = t10 产物 `22ada28d0f500f2b`（24,108,644 B）；t103-test.apk 设备侧 base.apk 与本地 sha256 一致 |

## 二、dlopen 矩阵（dlopen_runner，dlopen RTLD_NOW + dlsym node::Start）

### 2.1 libnode dlopen + node::Start（01-dlopen-node-start.txt）

```
preloaded /data/local/tmp/t30-device/libc++_shared.so -> 0xa3fd4d21bc69673d
dlopened /data/local/tmp/t30-device/libnode.so -> 0x83e4c120ddd1aa87
node::Start resolved -> 0x7f1328e29c, calling with argc=2
HELLO_FROM_NODE / STDERR_LINE
node::Start returned rc=0        RC=0
```
**PASS**。libc++ RTLD_GLOBAL 预加载为必需项（同模拟器口径）。

### 2.2 node:sqlite（02-sqlite.txt）

```
SQLITE_BUILTIN_OK {"module":"node:sqlite","exports":["DatabaseSync","Session","StatementSync","backup","constants"],
"sqliteVersion":"3.54.1","insertedChanges":1,"row":{"id":1,"value":"android-arm64-real"},
"arch":"arm64","platform":"android"}     RC=0
```
**真机 arm64 可用**（内存库建表/插入/读回全通，bionic 无 glibc 坑）。

### 2.3 原生模块矩阵（03-native-matrix.txt，生产 payload=t10 engine.zip 解包 JS-only）

| 模块 | 结果 | 机理 |
| --- | --- | --- |
| node-pty（stock require） | FAIL `Cannot find module './prebuilds/android-arm64/pty.node'` | 精简树无 prebuilds |
| sharp（stock require） | FAIL `Cannot find module 'detect-libc'` | 精简树缺依赖链 |
| koffi | FAIL `Cannot find module './src/koffi/index.cjs'` | 包内无原生产物 |
| sherpa-onnx-node | FAIL `Could not find sherpa-onnx-node` | 仅 win-x64 二进制 |
| hello-addon.node（t10 构建） | **PASS**（见 2.4） | N-API 导出真机可用 |

### 2.4 已发布 prebuild 直 dlopen + hello-addon（04/05）

```
DLOPEN node-pty alias prebuild (published linux-arm64 renamed) FAIL code=ERR_DLOPEN_FAILED
  msg=dlopen failed: library "libutil.so.1" not found: needed by .../probes/node-pty-alias/prebuilds/android-arm64/pty.node
ADDLON_SMOKE {"arch":"arm64", ... "hello":"world"}    RC=0   (liblogshim.so 预加载时)
```
**ERR_DLOPEN_FAILED 真机复验成立**（glibc 依赖缺失，真机无翻译层掩盖）；hello-addon（N-API，DT_NEEDED libnode+liblogshim+libc++_shared）真机 PASS。

### 2.5 t103 APK install→boot（06-t103-install-boot.txt）

```
I T103 : install: engine.zip sha256=22ada28d0f500f2b… sha16=22ada28d0f500f2b
I T103 : finishInstall: DONE sha=22ada28d0f500f2b (verify deferred to boot: libnode not yet staged)
I T103 : BOOT: current=22ada28d0f500f2b dir exists
I T103 : BOOT: symlink consistent -> engine-engine-22ada28d0f500f2b
I T103 : VERIFY PASS: resolved=/data/user/0/com.dsh.t103/files/engine/libnode.so
I T103 : BOOT: VERIFY PASS sha=22ada28d0f500f2b
```
**APK lib/ 通道（libt103inst/libt103log shim）+ app-private dlopen 全链路真机闭合**。

## 三、判定（S-2 真机口径）

**Go（功能口径）**：dlopen libnode + node::Start、node:sqlite、hello-addon N-API、t103 install→boot 全通；ERR_DLOPEN_FAILED 复验成立；生产 payload JS-only 结论登记为 **M1 移植项**（第三方原生模块真机可用性未闭合）。

**未闭合（如实）**：第三方原生模块真机可用性（M1）；APK 内 WebView 端到端（S-1 口径）；16KB 页对齐（本机 4KB）。

## 四、工具与复跑

- 工具：`repo/spike/tools/t30-device/`（dlopen_runner.c/.exe、native-matrix.js、sqlite-check.js、prebuild-probe.js、addon-smoke.js、t26-formal-rerun.ps1、t26-t103fix.ps1）
- 复跑：`powershell -NoProfile -ExecutionPolicy Bypass -File repo/spike/tools/t30-device/t26-formal-rerun.ps1`（真机分支）
- 踩坑记录：adb shell 内嵌 `-E " I T103| E T103"` 引号管道经 PowerShell 传递失败（grep 语法错）→ 改单模式 `grep T103`；install 模式需 ≥90s（3260 文件解包+fsync）
- 本卡未 commit（队长集成）；历史证据只追加（本目录为新建）。
