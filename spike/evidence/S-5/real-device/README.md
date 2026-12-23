# S-5 真机 · 原生模块调用链实测（t58）

> **口径**：R4-RUNNER/A-runner.md 探针套件照搬到真机上下文（d25353bb，arm64-native，无翻译层）。
> 模拟器口径证据在 `R4-RUNNER/raw/`（A1–A7），不混记；S-2 真机目录（t26）另有 dlopen 矩阵口径，本目录是
> r4-runner 正规套件（node-runner.sh wrapper + checks/*）的真机复跑 + DT_NEEDED 行为分析。
> **任务**：t58 · **执行**：native1 · **日期**：2026-12-24 02:14–02:16（Asia/Shanghai）

## 1. 环境

| 项 | 值 |
|---|---|
| 设备 | d25353bb（OnePlus 7T Pro / HD1913），Android 12 / API 31，arm64-v8a（abilist: arm64-v8a, armeabi-v7a, armeabi） |
| 翻译层 | `ro.dalvik.vm.native.bridge=0`（真机无翻译层；进程名直接 `node-runner`，对照模拟器 `ndk_translation_program_runner_binfmt_misc_arm64`） |
| SELinux | Enforcing |
| 产物（staged baseline 口径） | libnode.so = baseline `0cde2414…519c`（138,701,472 B）；node-runner `c59fcffb…`；liblogshim.so `3d17855c…`；hello-addon.node `7fdd1e86…`；node-runner.sh `3485e84c…`；12 文件清单见 `repo/out/r4-runner/dist/engine/SHA256SUMS.txt` |
| 设备放置 | `/data/local/tmp/r4-runner/`（dist/engine + probes/node_modules，183 文件） |
| staging 命令 | `stage.ps1`（校验 baseline hash 后写 `repo/out/r4-runner/`）→ `adb -s d25353bb push` |

## 2. DT_NEEDED 与真机 bionic 行为

**libnode.so（baseline）**：`libc++_shared.so`、`libm.so`、`libdl.so`、`libc.so` —— **无 liblog 依赖**。
**node-runner / hello-addon.node**：`libnode.so`、`liblogshim.so`、`libc++_shared.so`、`libdl.so`、`libc.so`。

真机系统库：`/system/lib64/liblog.so`（62,264 B，2023-03-17）与 `/system/lib64/libc++.so` 均存在。

**行为实测（08-noshim-tier1.txt）**：移走 `liblogshim.so` 后 wrapper 直接拒绝：
`node-runner: missing runtime file: …/runtime/arm64-v8a/liblogshim.so`，`__RC=97`；恢复后 tier1 复跑 PASS。
⇒ 当前 staged runner/addon 的 DT_NEEDED 把 shim 钉死为必需件（wrapper 预检 + 链接依赖双保险）；
真机 bionic 本身有真 liblog.so，但本套件二进制按 shim 构建，设备原生重编可直接 DT_NEEDED
`liblog.so`（模拟器同样有 /system/lib64/liblog.so，shim 当初是为 arm64 翻译上下文准备的符号兼容层）。

## 3. 三档 + 探针结果

| 档/探针 | 命令 | 结果 | 关键输出 |
|---|---|---|---|
| 一档 version | `./node-runner.sh -e 'console.log(process.version)'` | **PASS** | `v24.22.3`，`__RC=0` |
| 二档 N-API addon | `./node-runner.sh checks/addon.js` | **PASS** | `ADDON_LOADED … "called":{"hello":"world","version":"napi 10"}`，`__RC=0` |
| env | `./node-runner.sh checks/env.js` | **PASS** | `osMachine:"aarch64"`（真机，对照模拟器 `"x86_64"`）；`ldLibraryPath` 三段路径实证 |
| node:sqlite | `./node-runner.sh checks/sqlite.js` | **PASS** | `SQLITE_BUILTIN_OK … sqliteVersion 3.54.1 … row {"id":1,"value":"android-arm64"}` |
| node-pty（stock） | `./node-runner.sh checks/node-pty.js` | **FAIL（未改包）** | stock 无 android prebuild；直接 dlopen 上游 linux-arm64 ELF：`ERR_DLOPEN_FAILED library "libutil.so.1" not found`（glibc 依赖，真机无翻译层掩盖，与模拟器同语义） |
| sharp（stock + 官方 linux-arm64） | `./node-runner.sh checks/sharp.js` | **FAIL（未改包）** | stock 拒绝 android-arm64 runtime；官方 `@img/sharp-linux-arm64` 直 dlopen：`ERR_DLOPEN_FAILED library "libvips-cpp.so.8.18.7" not found` |
| 三档 HTTP fixture | `./node-runner.sh bin/dsh.js` + adb forward | **PASS** | 设备内监听 127.0.0.1:18788，主机侧 `HTTP/1.1 200 OK` + JSON（synthetic fixture，非生产引擎）；进程名 `node-runner`（真机原生） |

原始输出：`01-tier1-version.txt`、`02-addon-napi.txt`、`03-env.txt`、`04-sqlite.txt`、`05-node-pty.txt`、
`06-sharp.txt`、`07-tier3-http.txt`（+ cleanup）、`08-noshim-tier1.txt`、`09-restored-tier1.txt`、
`00-device-baseline.txt`。

## 4. 判定

**Go（真机功能口径）**：node-runner wrapper 启动、node::Start 退出码、N-API addon 加载调用
（hello/napi 10）、node:sqlite 内置模块（建表/插入/查询）、设备内 loopback HTTP——七项全通，
全部真机 arm64-native 实测，`osMachine=aarch64` 与进程名直证无翻译层。

**NoGo（第三方原生模块，未改包）**：node-pty 与 sharp 在真机与模拟器同语义失败——
stock 无 Android 产物；上游 glibc 预构建直 dlopen 因 `libutil.so.1`/`libvips-cpp.so.8.18.7`
缺失失败。**真机新增口径**：无翻译层 ⇒ 失败原因是 glibc 依赖缺失本身，不是翻译层行为差异；
这两个模块的真机可用性属 M1 移植项（需 Android 重编或补依赖），不判通过。

**DT_NEEDED 真机结论**：baseline libnode 无 liblog 依赖（真机 bionic 直接满足系统库面）；
staged runner/addon 因构建时 DT_NEEDED liblogshim.so 而钉死 shim 为必需件——设备原生重编
可直接链真 liblog.so，shim 非设备侧必需。

## 5. 遗留

- node-pty / sharp 真机可用性（M1 移植项）：需 Android 重编或补 glibc→bionic 依赖，未做。
- 本套件用 baseline libnode（0cde2414）+ shim；t9/t10 重链产物（`-llog` 直链）口径的
  真机复跑归 S-2/real-device-rerun2 既有证据（libnode sha256 4673235487…），不重复。
- 深链/权限页流程（S-5 手册主口径）未在本卡执行——本卡范围限原生模块调用链（队长派卡口径）。
