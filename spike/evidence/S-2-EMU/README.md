# S-2-EMU · x86_64 模拟器经 ndk_translation 运行 arm64 引擎 · Evidence

> 执行人：captain（lead）直接实测 · 时间 2026-12-23 09:24 → 09:33（Asia/Shanghai）
> 前置：`spike/evidence/EMU-1/README.md` §5（EMU-1 ✅ Go，功能口径）
> **本文回答的问题**：EMU-1 §6 O2 留的口子——x86_64 guest 的 `abilist` 里那个 `arm64-v8a` 到底能不能跑 T001 的 arm64 `libnode.so`？
> **答案（实测）**：**能**。arm64 机器码、`libnode.so` 加载、`node::Start` 启动、N-API addon 调用、loopback HTTP 全部通过。
> ⚠️ **这不是本目录首次发现**（09:35 自查修正）：同一件事已由 **`repo@1e0e26a`**（看板流水 t5 R4 探针，判定 B「翻译层可跑真 libnode.so + 重编 N-API 插件」，`spike/evidence/R4-PROBE/README.md` 394 行）与 **`repo@9fc18f3`**（t17 `node-runner.sh` 三档通过：Node v24.22.3 / ARM64 N-API `hello="world"`、`napi 10` / 设备内合成 HTTP fixture 经 adb forward 取到 `HTTP/1.1 200 OK`，`spike/evidence/R4-RUNNER/A-runner.md`）**先行落仓**。看板 v5 §一 R4 行（`任务看板.md` L194）也已写明「S-2 功能验证可在模拟器做，不再全量阻塞」。
> 本卡的**增量只有三点**：① 把结论压缩成可一键重放的最小载体（`arm64run.c` + `emu_engine_probe.js` + `logshim.c`，不依赖 t17 的 `node-runner.sh` 包装）；② 补上具体数字：`node::Start` 冷启动 wall **1.9 s**、能力探针 **3.3 s**（含 `listen 127.0.0.1:0` 由内核分配 39523 并自请求 200、`sha256×20000` 855 ms、JIT 2e7 循环 554 ms）；③ 记录一条与 t17 外挂 `liblogshim.so` **不同的替代解法**：由宿主可执行文件 `-rdynamic` 导出 `__android_log_print`（§3 步骤 2）。其余一律视为复述/再确认。
> **口径警告**：这是「x86_64 模拟器 + Google ndk_translation」的功能口径，**不等于 arm64 真机运行期**，不关闭 R4，不得引用任何性能数字作 S-6 结论。

---

## 0. 结论摘要

| # | 判定项 | 结果 | 关键实测值 |
|---|---|---|---|
| 1 | 镜像是否带 arm64 翻译层 | ✅ 有 | `ro.dalvik.vm.native.bridge = libndk_translation.so`、`ro.enable.native.bridge.exec = 1`、`ro.dalvik.vm.isa.arm64 = x86_64`；`/system/bin/arm64/{app_process64,linker64}`；`/system/lib64/arm64/` 56 个译制库 |
| 2 | 我们自己编译的 arm64 ELF 能否执行 | ✅ 能 | 探针打印 `probe: machine=aarch64 built=Dec 23 2026 09:27:45`；`uname -m` 仍为 `x86_64`（翻译层不改内核口径） |
| 3 | T001 arm64 `libnode.so` 能否 dlopen | ✅ 能（需两个前置） | `dlopen OK: /data/local/tmp/libnode.so`。前置①先按绝对路径 `dlopen(RTLD_GLOBAL)` 加载 `libc++_shared.so`；前置②宿主可执行文件必须 `-rdynamic` 导出 `__android_log_print` |
| 4 | node 引擎能否真跑 | ✅ **能，且很快** | `node::Start` → stdout `24.22.3`，返回 0，**总 wall 1.9 s** |
| 5 | 引擎能力面（fs/net/http/crypto/JIT） | ✅ 全通过 | 见 §4：`platform=android`、`arch=arm64`、`listen 127.0.0.1:0` 成功、自请求 200、`napi 10` |
| 6 | N-API addon（生产同类） | ✅ 加载并调用成功 | `ADDON keys=hello,version` / `hello()=world` / `version()=napi 10` |
| 7 | 能否替代真机 | ❌ 不能 | 翻译层开销、arm64 真机 ABI、国产 ROM 保活、内存档位仍须 ≥1 台 arm64 真机 |

**对排期的影响（口径修正）**：「`T001-X64`（t2）不是 S-2 模拟器功能口径的硬前置」这一条，**看板 v5 早已由 t5/t17 的落仓证据给出**（`任务看板.md` L94「t5 后 S-2 的功能验证可先在模拟器做」、L194 R4 行）。本卡只是再确认，未改变任何已定结论；t2 的存废与 x86_64 原生对照组仍按看板 §四/t9 链决策，不在本卡擅自降级。

---

## 1. 环境（沿用 EMU-1 已 Go 的环境，未改动）

| 项 | 值 |
|---|---|
| AVD / 设备 | `dsh_x86_64` → `emulator-5554`（在线，另一台 `emulator-5556` 亦在跑，本卡只用 5554） |
| guest | Android 15 / API 35，`sdk_gphone64_x86_64`，`fingerprint google/sdk_gphone64_x86_64/emu64xa:15/AE3A.240806.043/12960925:userdebug/dev-keys` |
| 显示 / 内存 | 1080×2400 density 420；QEMU `-cpu android64 -enable-whpx -smp cores=4 -m 2560` |
| adb | `C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe`（1.0.41 / 37.0.3-16887417），`adb root` 可用（`restarting adbd as root`） |
| NDK | `C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin`（clang，`aarch64-linux-android21-clang.cmd`） |
| 被测产物 | `engine/prebuilts/arm64-v8a/libnode.so`（138,701,472 B，T001 产出，未重编）；`out/r4-runner/dist/engine/native/arm64-v8a/hello-addon.node`（10 KB 级） |
| 工作目录 | 设备侧全部在 `/data/local/tmp/`（可写，root + shell 均可） |

---

## 2. 探针与构建命令（可复现）

三个宿主可执行文件 + 一个 shim，源码全部在本目录：

| 文件 | 作用 | 构建命令（一条） |
|---|---|---|
| `arm64probe.c` + `logshim.c` | dlopen/dlsym 通用探针，支持 `PROBE_PRELOAD`（冒号分隔，先以 `RTLD_GLOBAL` 加载） | `aarch64-linux-android21-clang.cmd -O0 -w -rdynamic -o arm64probe3 arm64probe.c logshim.c -ldl` |
| `arm64run.c` + `logshim.c` | **引擎启动器**：dlopen `libnode.so` → dlsym `_ZN4node5StartEiPPc` → 调用；退出码 = node 退出码 | `aarch64-linux-android21-clang.cmd -O0 -w -rdynamic -o arm64run arm64run.c logshim.c -ldl` |
| `logshim.c` | 在可执行文件里定义 `__android_log_print/vprint/write/assert`（见 §3 踩坑） | 同上，作为源文件参与链接 |
| `emu_engine_probe.js` | 跑在 node 内部的能力探针（fs / 127.0.0.1:0 监听 + 自请求 / crypto / JIT 计时） | 无需构建，`arm64run <js>` |

推送与运行（`adb push` 吞吐实测：138,701,472 B / 1.868 s ≈ **70.8 MB/s**）：

```powershell
$adb -s emulator-5554 push arm64run libc++_shared.so libnode.so hello-addon.node emu_engine_probe.js /data/local/tmp/
$adb -s emulator-5554 shell chmod 755 /data/local/tmp/arm64run
$adb -s emulator-5554 shell "/data/local/tmp/arm64run -p process.versions.node"
$adb -s emulator-5554 shell "/data/local/tmp/arm64run /data/local/tmp/emu_engine_probe.js"
```

`libc++_shared.so` 取自 `C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\aarch64-linux-android\libc++_shared.so`（9,485,032 B）。

---

## 3. 让 `dlopen(libnode.so)` 成功的两个必要条件（本卡最硬的技术结论）

`libnode.so` 有 576 个 UND 符号。按下面的顺序逐个消解，每一步都有原始报错为证：

1. **`libc++_shared.so` 不在 default namespace 搜索路径**

   ```text
   dlopen failed: library "libc++_shared.so" not found: needed by /data/local/tmp/libnode.so in namespace (default)
   ```
   `/system/lib64/arm64/libc++_shared.so` 存在但不可用（namespace 限制）。修法：**先按绝对路径 `dlopen(RTLD_GLOBAL)` 加载一份 libc++_shared.so**（NDK 版本），再 dlopen libnode —— 满足其 DT_NEEDED。

   走不通的旁路（都实测失败，别再试）：
   - `LD_PRELOAD=/data/local/tmp/libc++_shared.so` → `CANNOT LINK EXECUTABLE "/system/bin/ndk_translation_program_runner_binfmt_misc_arm64": "/data/local/tmp/libc++_shared.so" is for EM_AARCH64 (183) instead of EM_X86_64 (62)`（预加载作用在 x86_64 的 runner 上，不是我们的进程）。
   - 写进 `/system/lib64/arm64/`：`adb root` 可用但 `adb remount` → `Device must be bootloader unlocked`，push 报 `remote couldn't create file: Read-only file system`；`/linkerconfig/` 侧不可改。

2. **`__android_log_print` 必须由宿主可执行文件导出**

   ```text
   dlopen failed: cannot locate symbol "__android_log_print" referenced by "/data/local/tmp/libnode.so"...
   ```
   `/system/lib64/arm64/liblog.so` 确实导出 `__android_log_print@@LIBLOG`（带版本），但 dlopen 解析的是未加版本的引用；实测**预加载 `liblog.so` 或自建 `liblogshim.so`（dlopen + RTLD_GLOBAL）都不能满足它**。唯一有效解法：把 shim 编进启动器并用 **`-rdynamic`**（`--export-dynamic`）导出。加了之后：

   ```text
   21: 00000000000011c4   276 FUNC    GLOBAL DEFAULT    14 __android_log_print
   ```

   踩坑记录：同一段 shim 源码不加 `-rdynamic` 时 `llvm-readelf --dyn-syms` 查不到该符号，dlopen 依旧失败——第一次 v5/v6 之间就是这个差异。另：`logshim.c` 需要 `#include <stdlib.h>` 才能用 `abort`（NDK clang 报 `call to undeclared library function 'abort'`）。

   > 这条对 **APK 侧**同样成立：宿主 APK/启动器必须以导出该符号的方式承载 `libnode.so`，或改用 T001 的 relink 方案（去掉 DT_NEEDED 依赖并自带符号），见 `spike/evidence/R4-RUNNER/README.md` 的 `node-runner.sh` STATUS 注记。

---

## 4. 原始实测输出（未加工）

`run-node-version.txt`：

```text
preload OK: /data/local/tmp/libc++_shared.so
dlopen OK: /data/local/tmp/libnode.so
dlsym OK: napi_get_version -> 0x7cf74e28e300
napi_get_version() = 1
```

`arm64run -p process.versions.node`（**决定性一条**）：

```text
preload OK: /data/local/tmp/libc++_shared.so
dlopen OK: /data/local/tmp/libnode.so
dlsym node::Start -> 0x7d61caa5d29c
---- calling node::Start(argc=3) ----
24.22.3
---- node::Start returned 0 ----
```
Measure-Command：**1.9 s**（含进程启动、dlopen 132 MB、V8 快照反序列化、执行 `-p`）。

`engine-probe.out.txt`（`arm64run /data/local/tmp/emu_engine_probe.js`，脚本自带 exit 1 断言，输出 `ALL PASS` 才算过）：

```text
node      = 24.22.3
arch      = arm64 | platform = android
v8        = 13.6.233.17-node.63 | uv = 1.52.1 | openssl = 3.5.9
cpus      = 4 | freemem MB = 1202
hostname  = localhost | tmpdir = /data/local/tmp
fs        = OK
listen    = OK 127.0.0.1:39523
http      = OK 200 hello-from-translated-node
crypto    = OK sha256x20000 in 855ms  tail=2f5c2a9aa360
jitloop   = 554ms (n=59999997)
ALL PASS
```
总 wall **3.3 s**，exit 0。要点：`process.arch = arm64` 而内核 `uname -m = x86_64`（证明跑的是译制路径而非误用 x86_64 产物）；`listen 127.0.0.1:0` 由内核分配端口 39523 并回环自请求 200 —— 这正是引擎 webserver 的绑定口径。

`addon-probe.out.txt`：

```text
---- calling node::Start(argc=2) ----
ADDON keys=hello,version
hello()=world
version()=napi 10
---- node::Start returned 0 ----
```

### 4.1 一处需要复核的读数

`napi_get_version()` 经 `dlsym` 后按 `int(*)(void)` 调用返回 **1**，而 addon 内 `process.versions.napi` / `version()` 给出 **10**。不影响本卡任何结论（引擎与 addon 都走通了），疑为译制层对返回寄存器/未声明原型的处理差异；后续如需 NAPI 数值，以引擎内 `process.versions.napi` 为准。已登记为 §7 Q1。

---

## 5. 与既有卡片/证据的关系

| 关联 | 说明 |
|---|---|
| `spike/evidence/EMU-1/README.md` §6 **O2** | O2 提出「abilist 含 arm64-v8a 但翻译层未测」——本卡即该实验的结果，O2 已闭合为「已测：可用（模拟器口径）」 |
| `spike/evidence/EMU-1/README.md` §5.3 S-2-EMU 行 | 该行要求「先由 t2 产出 x86_64 libnode 再验收」——本卡证明**不需要**第二 ABI 即可做功能口径验收，t2 定位改为「可选： cleaner 原生口径」 |
| `out/r4-runner/dist/engine/` | 已有 `node-runner.sh` + `runtime/arm64-v8a/{node-runner,liblogshim.so,libc++_shared.so}` + `prebuilts/arm64-v8a/libnode.so` + `native/arm64-v8a/hello-addon.node` + `checks/{env,addon,node-pty,sharp,sqlite}.js`。**但 `bin/dsh.js` 头注释自陈是 R4 传输冒烟夹具（synthetic fixture），不是真引擎** |
| `spike/evidence/R4-RUNNER/` | 同题材的宿主/设备侧三档实测；本卡新增的是「x86_64 guest 上跑 arm64」这一条 |
| WebView | `com.google.android.webview 124.0.6367.219`（EMU-1 §4.5 实测；矩阵对比见 `spike/evidence/S-1/README.md`，commit `repo@9f1f000`） |

---

## 6. 建议处置（待 captain/用户确认，不在本文擅自改看板状态）

1. **`T001-X64`（t2）**：从 S-2-EMU 的硬依赖上摘下，降为 ⏸（可选）。价值仅剩「x86_64 原生口径的对照组」，代价是构建机数小时 + arm64 产物哈希回归核对（`0cde2414…` 不得变）。
2. **`S-2-EMU`（t3）**：可以立刻开工，且**依赖只剩 t1**。真任务是把 `dist/engine/` 换成**真引擎 dist**（当前 `bin/dsh.js` 是夹具）后跑：`GET /` 200 含 `#root` + token 鉴权 + 20 次启停无残留 + `checks/{node-pty,sharp,sqlite}.js` 三档原生依赖在译制层的存活情况。
3. **APK/T102 侧**：把 §3 的两个必要条件写进引擎打包规范（宿主符号导出 / relink 方案二选一），否则 APK 里 `System.loadLibrary` 会撞同一面墙。

## 7. 未验证 / 开放问题

| # | 事项 |
|---|---|
| Q1 | `napi_get_version` 经 dlsym 返回 1 的成因（见 §4.1） |
| ~~Q2~~ | ~~真引擎 dist（非夹具）在译制层的启动耗时、内存峰值、20 次启停残留~~ → **已实测关闭**（t10 追加证据）：20 次启停全 OK、kill 后残留进程 0，见 `10-cycle20.txt`；启动链与 HTTP 冒烟见 `07-real-engine-boot.txt`；原生依赖三档见 `09-native-deps.txt` |
| ~~Q3~~ | ~~`node-pty` / `sharp` / `sqlite` 三类生产原生依赖在 ndk_translation 下能否加载~~ → **已实测关闭**（真引擎上下文）：node-pty FAIL（linux prebuild 依赖 `libutil.so.1`）、sharp FAIL（依赖 `libvips-cpp.so.8.18.7`）、sqlite PASS（内置模块），见 `09-native-deps.txt` |
| Q4 | 译制层的长期稳定性与磁盘占用（本卡最长单次 node 进程 3.3 s）→ 20 次循环已覆盖短期稳定性；长期稳定性仍未测 |
| Q5 | `-gpu host` 硬件 GPU（EMU-1 O1）与本卡无关，仍未测 |

## 8. t10 追加证据索引（真引擎 dist 冷启动链，2026-12-23）

| 文件 | 内容 |
|---|---|
| `07-real-engine-boot.txt` | 推送通道（tar）、启动命令、boot1→boot14 错误链与逐档修复、NARB shim 实现与踩坑、HTTP 冒烟原始输出（303 → cookie → 200，`<div id="root">` + `DSH Local Build`） |
| `09-native-deps.txt` | `checks/{node-pty,sharp,sqlite}.js` 三档原始输出与判定 |
| `10-cycle20.txt` | 20 次启停循环原始日志：`SUMMARY: ok=20 fail=0`，每轮 URL + residual=0 |

口径：本节全部为**真引擎 dist**（`out/r4-runner/dist/engine` 装配后推送到设备）上下文，
不是 §2 的合成探针；`bin/dsh.js` 夹具口径仍以 §2–§5 为准。
