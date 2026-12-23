# arm64-incremental.md — t54 · arm64 增量重建实测（全量 vs 增量 sha256 对账）

- 卡：t54（arm64 增量重建实测）· 执行 native2 · 2026-12-24 01:09–01:12
- 承接：arm64 干净重建（队长侧 job，00:01 起跑，01:00 完成，executor 3421.4s ≈ 57min，PASS）——同源正证：新产物 sha256 `196caf28…` 与盘上 prebuilt 逐位一致。

## 1. 目的

同工作目录、同脚本、**不 --clean** 再跑一遍 `build-libnode.sh arm64-v8a`：量增量时长（预期对象全 up-to-date → ninja 全 skip，仅 stage/addon），并对比增量 staged 产物与全量产物 sha256（是否逐位一致）。

## 2. 环境

- 工作目录：`C:/LOCAL/DSHA/.build`（T001_WORK_DIR 显式传同值，与干净重建一致）
- 命令：`bash engine/build-libnode.sh arm64-v8a`（无 --clean；runner 见 `tools/run-arm64-incremental.sh`）
- 其余环境同干净重建（Python 3.12 / NDK r30 / MinGW .build/mingw64 / ninja 1.13.2 / jobs=14 / Node v24.22.3 @ e63cab04 / LIBNODE_LINK_LOG=1）

## 3. 命令与原始输出（关键摘录，全文 `arm64-incremental-raw.txt`）

```
[t54-incremental] start 2026-12-24 01:09:44
[build] work dir   : C:/LOCAL/DSHA/.build
[build] target     : Node v24.22.3 / Android arm64-v8a / API 26 / APK_MIN_SDK 31
[prepare] source v24.22.3 @ e63cab040c09d43ceef8cb35508c40044614e906
[prepare] configured command list exists; reusing it
== [2/4] compile + link via libnode_exec.py ==
[   +0.0s] executor start root=C:\LOCAL\DSHA\.build\node-src\out\Release commands=5968 jobs=14
[   +0.0s]   before[4]cmd-ar 4/4 ran=0 skipped=4
…（全部批次 ran=0 skipped=N，sum ran=0 / sum skipped=81687）
== [3/4] stage libnode.so + public headers into prebuilts ==
staged C:\LOCAL\DSHA\repo\engine\prebuilts\arm64-v8a: libnode.so 138701472 bytes sha256=196caf28e6a789135b26394d4756aa33a8e0f1a24e6bd08ed54bf25b7c9b2a49; 98 headers
== [4/4] cross-compile N-API hello-addon ==
hello-addon (arm64-v8a): 10600 bytes, sha256 18b2348c…; DT_NEEDED libnode.so: True
undefined imported N-API symbols: 4; missing from libnode.so exports: 0
[build] PASS (host-side)
real 1m49.483s
```

## 4. 判定

**增量时长：wall 109.6 s（1m49.5s），rc=0**（干净全量 executor 3421.4s ⇒ **≈31.2× 提速**）。

- **零重编译**：executor commands=5968，全部批次 `ran=0`（sum ran=0 / sum skipped=81,687）——对象全 up-to-date，ninja 仅校验图；连 link 都未重跑（libnode.so 在 out/ 内已 up-to-date，stage 直拷）。
- **三处 sha256 逐位一致**：干净重建产物 = 增量 re-stage 产物 = 增量前盘上 prebuilt = `196caf28e6a789135b26394d4756aa33a8e0f1a24e6bd08ed54bf25b7c9b2a49`（138,701,472 B）⇒ **同源二次构建（增量路径）产物与全量产物逐位一致**。
- hello-addon 增量重编（10,600 B `18b2348c…`）ABI 断言全绿（missing=0）。

**结论（承接 t52 口径）**：arm64 口径下「同源可复现」双路径均成立——干净重建与增量重建产物逐位一致；x64 侧的不一致已被 t52 定案为源码漂移（730e8dc -llog）所致，与构建确定性无关。**U-3 / M1 交付线可把「prebuilt 产物 = 当前源码状态的确定性函数」作为口径**（arm64 实测背书；x64 待同源二次构建补测，≈67min，可选）。

## 5. 遗留

- x64 同源二次构建未做（可选补测）。
- 增量 109.6s 的构成：stage（拷 138MB + 98 头）+ addon 编译 + python 开销；若交付线要「秒级」口径，需评估 stage 拷贝本身成本。
- 本卡未改动任何入库产物（re-stage 落回原路径，字节未变）。
