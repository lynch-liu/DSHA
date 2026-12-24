# S-2 real-device VERIFY rerun (t30) — 真机 arm64 原生模块矩阵复跑

- 设备: OnePlus 7T Pro (d25353bb), Android 12 / API 31, arm64, 4KB 页, SELinux Enforcing
- 日期: 2026-12-23 23:30–23:35 (+08:00)
- 触发: 队长授权恢复后复跑 t30 VERIFY（设备内 arm64 原生模块矩阵），以 **t103 壳当前 LIVE 引擎载荷**（`files/engine-f53f57659169b139/`，payload sha256 `f53f57659169b139…`，2026-12-23 23:19 重建后的载荷）为 require() 解析根。
- 运行器: `dlopen_runner`（dlopen libnode.so + dlsym node::Start + 调用）在 **app 私有目录** `files/t30-matrix/` 内以 `run-as com.dsh.shell`（app uid）执行——`/data/local/tmp` 下 app 域不能 exec（SELinux），且 app 私有 node_modules 0700 只有 app uid 可读。
- 证据: `01-dlopen-node-start.txt` `02-sqlite.txt` `03-native-matrix.txt` `04-prebuild-err.txt` `05-addon-napi.txt`（本目录）

## 结果

| # | 探针 | 结果 | 关键输出 |
|---|------|------|----------|
| 01 | dlopen libnode.so + node::Start（hello.js） | **PASS** | `HELLO_FROM_NODE`；node::Start rc=0 |
| 02 | node:sqlite（内置 SQLite） | **PASS** | `SQLITE_BUILTIN_OK` sqliteVersion 3.54.1，insertedChanges=1，row 回读 arm64/android |
| 03 | LIVE 载荷原生模块矩阵（node-pty / sharp / koffi / sherpa-onnx-node，stock require） | **全 FAIL** | node-pty: `Failed to load native module: pty.node … Cannot find module './prebuilds/android-arm64/pty.node'`（载荷树无 prebuilds）；sharp: MODULE_NOT_FOUND（`semver` → `./internal/…` 缺失，精简树丢 JS 文件）；koffi: `Cannot find module './src/koffi/index.cjs'`；sherpa-onnx-node: 模块本体缺失 |
| 04 | 已发布 prebuild 直 dlopen（node-pty linux-arm64 改名 alias） | **FAIL（复验 t26）** | `ERR_DLOPEN_FAILED dlopen failed: library "libutil.so.1" not found … in namespace (default)`——glibc 依赖在 bionic 不可解析 |
| 05 | hello-addon.node N-API（liblogshim.so RTLD_GLOBAL 预加载） | **FAIL** | `ERR_DLOPEN_FAILED dlopen failed: library "/data/…/hello-addon.node" not found`，node::Start rc=1（与 t26 05 同型失败；liblogshim 预加载后 addon 仍不可加载，S-1 N-API addon 真机路径未绿） |

## 与 t26（2026-12-23 22:01，probes 取自 t10 engine.zip）的对照

- 01/02: 同 PASS（node::Start、node:sqlite 3.54.1）。
- 03: t26 用 t10 zip 解包的 probes（同样精简）；本次直接打 LIVE 载荷——结论一致：**生产载荷树不含原生二进制/部分 JS 内部文件**，stock require 全部失败；这不是运行时 dlopen 能力问题，是 M1 移植项（原生模块需针对 bionic 重建 prebuild/源码）。
- 04: 同 ERR_DLOPEN_FAILED（libutil.so.1）——已发布 linux prebuild 在 bionic 上不可用，复验成立。
- 05: 同 ERR_DLOPEN_FAILED——S-1 的 N-API addon 真机 dlopen 仍未通过（模拟器 S-2-EMU 口径通过，真机口径失败），列入 M1。

## 结论（供 t30 判定）

真机 arm64 口径：**libnode dlopen + node::Start + node:sqlite = 绿**；**原生第三方模块（node-pty/sharp/koffi/sherpa）与 N-API addon = 红**，失败根因均为载荷树缺 bionic 原生产物（+ 已发布 prebuild 带 glibc 依赖），属 M1 移植项，非 S-2 环境阻断。S-2 真机缺口以本目录证据闭合（功能口径）。
