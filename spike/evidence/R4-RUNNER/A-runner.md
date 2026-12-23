# R4 runner：A 段当前基线实测（t17）

> 作者：emu17（t17 A 段）。时间：2026-12-23（Asia/Shanghai）。
> 设备：`emulator-5554`（既有 `dsh_x86_64`，API 35 / Android 15）。未使用 `emulator-5556`，未改动其他成员的 AVD/进程/文件。
> 范围：只验证**当前** `libnode`（baseline `0cde2414…519c`）+ `liblogshim.so` 下，`dist/engine/` 契约中的 ARM64 runner 能否从 Android 启动并完成三档冒烟，以及若干原生模块依赖的可加载性。**不采性能数字，不替代真机，不判 t9 的“不再需要 shim”。**

## 1. 结论先行

| 项目 | 状态①：当前 baseline + `liblogshim.so` | 状态②：t9 重链版、无 shim |
|---|---|---|
| 一档：`-e 'console.log(process.version)'` | **通过**，`v24.22.3`，`__RC=0` | **待 t9，未判** |
| 二档：ARM64 原生 addon（N-API） | **通过**，`hello-addon.node` 成功调用，`__RC=0` | **待 t9，未判** |
| 三档：`bin/dsh.js` 启动 HTTP 服务 | **合成 fixture 通过**：设备内监听 `127.0.0.1:18788`，经 adb forward 取到 `HTTP/1.1 200 OK` + JSON；**不是生产 DSH 引擎** | **待 t9，未判** |

原生能力探针同属状态①，只说明当前 runtime 的实测能力：

| 探针 | 结果 | 关键原始错误 / 证据 |
|---|---|---|
| Node 内置 `node:sqlite` | **可用** | `SQLITE_BUILTIN_OK`：SQLite `3.54.1`，建表/插入/查询成功；上游使用内置模块，无需 `better-sqlite3` |
| N-API `hello-addon.node`（`libnode.so` + shim） | **可用** | `ADDON_LOADED`，`arch=arm64`，`hello → "world"`，`version → "napi 10"` |
| `node-pty` 0.35.5 | **不可用（未改包）** | stock：没有 `prebuilds/android-arm64`；上游 glibc `linux-arm64/pty.node` 直接 `dlopen`：`ERR_DLOPEN_FAILED`，`library "libutil.so.1" not found` |
| `sharp` 0.35.5 | **不可用（未改包）** | stock：`Could not load the "sharp" module using the android-arm64 runtime`；官方 `@img/sharp-linux-arm64@0.35.5` 入口：`ERR_DLOPEN_FAILED`，`library "libvips-cpp.so.8.18.7" not found`（连包内 libvips 也没有被试到可加载） |

**口径限制：**

- 以上全部是**当前 baseline + shim**。`liblogshim.so` 是临时日志符号兼容层；t9 交付重链 `libnode.so` 后必须用新 hash 复跑无 shim 版本，届时才能填状态②。本文件不预判结果。
- 三档用的是 tracked 的 `fixture/bin/dsh.js`（Node 内置 `http` 的合成传输探针），只证“ARM64 Node 能在设备回环上服务 HTTP 并能被取到”。本机没有 M1 的 `:engine`、真实 `dsh.js` 或 APK 壳层；不外推到 WebView/CSS/WS/完整前端。
- 当前通过路径依赖运行时动态链接器加载 `liblogshim.so`；Node 内 `process.env.LD_LIBRARY_PATH` 为 `null`，不据此声称该环境变量可从业务 JS 读取。
- 无性能测值、无真机结论、无 arm64 翻译层通用性结论。

## 2. 产物与 staging

**Tracked 写入（只在本任务范围，未 commit）：**

- `repo/scripts/node-runner.sh`：自包含的 `#!/system/bin/sh` 包装器，`$(dirname "$0")` + `pwd -P` 求 engine 根，不依赖调用者当前目录或预先导出环境。固定设置运行时库搜索路径（`native/arm64-v8a`、`prebuilts/arm64-v8a`、`runtime/arm64-v8a`），导出 `DSH_RUNNER_ENGINE_ROOT`、保存 `DSH_RUNNER_CALLER_PWD`，`exec node-runner "$@"` 保留退出码。缺必需文件报错退出。
- `repo/spike/tools/r4-runner/`：`fixture/bin/dsh.js`、`checks/{env,addon,sqlite,node-pty,sharp}.js`、`stage.ps1`，以及 runner/shim 源码备份 `src/node_runner.c`、`src/logshim.c`（来源 `repo/out/r4-probe/src`）。
- `repo/spike/tools/r4-runner/`、`repo/scripts/node-runner.sh` 与 `repo/spike/evidence/R4-RUNNER/` 是本次新增；未修改其他成员文档或 AVD 配置。

**Scratch（未提交）：**

- `repo/out/r4-runner/dist/engine/` 是按约定生成的 `dist/engine/` 布局：

```text
dist/engine/
├── node-runner.sh
├── bin/dsh.js                         # 合成 http fixture，非生产
├── checks/*.js
├── native/arm64-v8a/hello-addon.node
├── prebuilts/arm64-v8a/libnode.so     # baseline，stage.ps1 固定旧 hash
└── runtime/arm64-v8a/{node-runner,liblogshim.so,libc++_shared.so}
```

- 生成命令：`powershell.exe -NoProfile -ExecutionPolicy Bypass -File C:\LOCAL\DSHA\repo\spike\tools\r4-runner\stage.ps1`。`stage.ps1` 只写 `repo/out/r4-runner/`，并校验 baseline `libnode.so` 为 `0cde2414…519c`，不悄悄换成新产物。
- 最终 12 文件 SHA-256 见 [`raw/A-manifest.txt`](raw/A-manifest.txt)。其中脚本 `3485e84c…b988f`；fixture `9674eb7b…88c0`；addon `7fdd1e86…0855`；baseline libnode `0cde2414…519c`；`liblogshim.so` `3d17855c…aaed`；`node-runner` `c59fcffb…6cf0`。
- 设备端放置：`adb -s emulator-5554 push repo/out/r4-runner/dist /data/local/tmp/r4-runner/`。目标目录不存在时，adb 将其内容落到 `/data/local/tmp/r4-runner/engine/`。`node-runner.sh`、runtime 的 `node-runner`、addon 设可执行位；未改系统分区。
- 第三方诊断包仅在 `repo/out/r4-runner/probes/node_modules/` 与 `downloads/`（从 `registry.npmjs.org` 取的 `node-pty`、`sharp@0.35.5`、`@img/sharp-linux-arm64@0.35.5`、`@img/sharp-libvips-linux-arm64@1.3.4`）。它们是对照实验输入，不是产品依赖，未进 tracked/APK。

## 3. 三档验证命令与原始输出

设备端原始记录逐字保存在 `raw/`（UTF-8，无 BOM）。以下 `$` 行是实际形参；每条均显式 `-s emulator-5554`，打包后由指定入口启动，不依赖调用者的 cwd。

### 一档（入口参数透传）— PASS

```sh
cd /data/local/tmp/r4-runner/engine && ./node-runner.sh -e 'console.log(process.version)'; echo __RC=$?
```

```text
node-runner: entering node::Start argc=3
v24.22.3
node-runner: node::Start returned rc=0
__RC=0
```

原始：[`raw/A1-tier1-version.txt`](raw/A1-tier1-version.txt)。

### 二档（ARM64 N-API addon）— PASS

```sh
cd /data/local/tmp/r4-runner/engine && ./node-runner.sh checks/addon.js; echo __RC=$?
```

```text
node-runner: entering node::Start argc=2
ADDON_LOADED {"path":"/data/local/tmp/r4-runner/engine/native/arm64-v8a/hello-addon.node","arch":"arm64","keys":["hello","version"],"called":{"hello":"world","version":"napi 10"}}
node-runner: node::Start returned rc=0
__RC=0
```

原始：[`raw/A2-tier2-addon.txt`](raw/A2-tier2-addon.txt)。`checks/env.js` 的运行时读数：[`raw/A3-runtime-env.txt`](raw/A3-runtime-env.txt)。

```json
{"version":"v24.22.3","versions":{"modules":"137","napi":"10","v8":"13.6.233.17-node.63","uv":"1.52.1"},"arch":"arm64","platform":"android","execPath":"/data/local/tmp/r4-runner/engine/runtime/arm64-v8a/node-runner","osMachine":"x86_64","osArch":"arm64","osRelease":"6.6.50-android15-8-g8adecb593e9b-ab12525588","glibcVersionRuntime":null,"cwd":"/data/local/tmp/r4-runner/engine","engineRootFromWrapper":"/data/local/tmp/r4-runner/engine","callerPwdFromWrapper":"/data/local/tmp/r4-runner/engine","ldLibraryPath":null}
```

这证明 `process.platform === "android"`、`process.arch === "arm64"`，以及真正经模拟器翻译执行的 ARM64 二进制（`raw/A7` 的进程名为 `ndk_translation_program_runner_binfmt_misc_arm64`）；不下放翻译层对真实设备的通用结论。

### 三档（设备内 loopback HTTP）— 合成 fixture PASS

启动（后台，输出到自己的 `smoke.log`、PID 写入 `smoke.pid`）：

```sh
cd /data/local/tmp/r4-runner/engine && (./node-runner.sh bin/dsh.js > smoke.log 2>&1 & echo $! > smoke.pid)
```

设备内进程、日志和主机侧 HTTP 请求：

```text
$ adb -s emulator-5554 shell "cat /data/local/tmp/r4-runner/engine/smoke.pid"
3225

$ adb -s emulator-5554 shell "ps -A -o PID,PPID,NAME,ARGS | grep node-runner | grep -v grep"
 3225     1 ndk_translation_program_runner_binfmt_misc_arm64 ... /data/local/tmp/r4-runner/engine/runtime/arm64-v8a/node-runner bin/dsh.js

$ adb -s emulator-5554 shell "cat /data/local/tmp/r4-runner/engine/smoke.log"
node-runner: entering node::Start argc=2
DSH_SMOKE_READY http://127.0.0.1:18788/

$ adb -s emulator-5554 forward tcp:18789 tcp:18788
18789
$ curl.exe --noproxy '*' -sS -i --max-time 20 http://127.0.0.1:18789/
HTTP/1.1 200 OK
content-type: application/json; charset=utf-8
content-length: 137
Date: Wed, 23 Dec 2026 01:01:19 GMT
Connection: keep-alive
Keep-Alive: timeout=5

{"fixture":"r4-runner-http-smoke","note":"synthetic transport fixture; not DeepSeek Harness","pid":3225,"node":"v24.22.3","arch":"arm64"}

# curl exit code: 0
```

`127.0.0.1:18789` 是开发机侧 adb forward，`18788` 是设备侧 fixture 监听端口；这不是 `adb reverse` 服务、不是 T107 的生产传输实现。完整记录（含清理）见 [`raw/A7-tier3-http.txt`](raw/A7-tier3-http.txt)。

清理：只向 `smoke.pid` 记录的 `3225` 发 SIGTERM，移除本次 `adb -s emulator-5554 forward`；随后 `ps` 无该 node-runner，`adb forward --list` 为空，再 curl 为 `(7) Connection refused`。无残留监听。SIGTERM 结束时设备日志未打印 `node::Start returned`，属预期清理，不记为一次正常退出码验证。

## 4. 原生模块探针（同状态①）

### 4.1 内置 SQLite — PASS

命令 `cd /data/local/tmp/r4-runner/engine && ./node-runner.sh checks/sqlite.js; echo __RC=$?`：

```text
node-runner: entering node::Start argc=2
SQLITE_BUILTIN_OK {"module":"node:sqlite","exports":["DatabaseSync","Session","StatementSync","backup","constants"],"sqliteVersion":"3.54.1","insertedChanges":1,"row":{"id":1,"value":"android-arm64"},"arch":"arm64","platform":"android"}
node-runner: node::Start returned rc=0
__RC=0
```

原始：[`raw/A4-sqlite.txt`](raw/A4-sqlite.txt)。仅验证内存库建表/写读；不外推磁盘备份、并发写入或性能。

### 4.2 `node-pty` — 未改包不可加载

命令 `cd /data/local/tmp/r4-runner/engine && ./node-runner.sh checks/node-pty.js; echo __RC=$?`，原始：[`raw/A5-node-pty.txt`](raw/A5-node-pty.txt)。

- 运行时：`platform=android`、`arch=arm64`。上游 stock `node-pty` 的加载器在 `build/Release`、`build/Debug`、`prebuilds/android-arm64` 中找 `pty.node`，没有 Android ARM64 产物，require 失败。
- 额外对照：把上游真实 glibc `prebuilds/linux-arm64/pty.node` 原样放到**仅实验用**的别名目录 `node-pty-android64-alias/prebuilds/android-arm64/`；stock JS 仍失败。
- 该 loader 会依次试多个路径，最后用不存在的 `./prebuilds/android-arm64/pty.node` 覆盖了真实错误；因此探针直接用 `process.dlopen` 加载真实 ELF，得到：

```text
ERR_DLOPEN_FAILED
dlopen failed: library "libutil.so.1" not found: needed by /data/local/tmp/r4-runner/probes/node_modules/node-pty/prebuilds/linux-arm64/pty.node in namespace (default)
```

结论：当前包不能开箱即用于 Android；没有证据表明只要改目录名就能用。未提供 Android 专用重编/PTY 功能验证，`node-pty` 业务能力不判通过。

### 4.3 `sharp` — 未改包不可加载

命令 `cd /data/local/tmp/r4-runner/engine && ./node-runner.sh checks/sharp.js; echo __RC=$?`，原始：[`raw/A6-sharp.txt`](raw/A6-sharp.txt)。

- 运行时：`platform=android`、`arch=arm64`。上游 stock `sharp` 的 JS 包装直接拒绝：`Could not load the "sharp" module using the android-arm64 runtime`（其支持的发行平台不含 Android）。
- 对照：scratch 中取了官方 `@img/sharp-linux-arm64@0.35.5`（glibc Linux ARM64）及其声明匹配的 `@img/sharp-libvips-linux-arm64@1.3.4`。由于该包 `exports` 只映射裸模块名 `@img/sharp-linux-arm64/sharp.node`，探针加载包内真实 CJS 入口 `index.cjs`，让它自行 require 自带 `.node`，得到：

```text
ERR_DLOPEN_FAILED
dlopen failed: library "libvips-cpp.so.8.18.7" not found: needed by /data/local/tmp/r4-runner/probes/node_modules/@img/sharp-linux-arm64/lib/sharp-linux-arm64-0.35.5.node in namespace (default)
```

- 这是默认动态链接器在本次加载条件下的原始报错，**不能据此断言任何配置下永远不能加载**。我们只验证了 stock 与直接加载官方 glibc 包这两条路径，二者均不可用；未验证补依赖或 Android 重编，更不能声称图像编解码可用。另，包内同时存在无关 Windows `win32-x64` 产物，不能当 Android 可用证据。

## 5. 复跑 / 交接

1. 重新 staging：`powershell.exe -NoProfile -ExecutionPolicy Bypass -File C:\LOCAL\DSHA\repo\spike\tools\r4-runner\stage.ps1`。
2. 推送到自己设备的独立目录，保留 `dist/engine/` 布局与可执行位；不要动 `emulator-5556` 或其他成员的 `/data/local/tmp`。
3. 二档/三档/探针分别运行 `checks/addon.js`、`bin/dsh.js`、`checks/{env,sqlite,node-pty,sharp}.js`，用设备端输出与退出码记录，不要以主机文件存在代替运行结果。
4. **t9 落地后复跑**：用 t9 的新 `libnode.so` hash 更新另一份 staged 快照并验证无 shim；在那之前状态②保持“未判”。不要覆盖本文件的状态①证据或把两次结果合并。
