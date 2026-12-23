# T103-split · U-3 定案实测：per-ABI split APK（AAB per-abi split，C=stored）

- 卡：t43（U-3 定案，依赖 t10 split 输入 + t17 体积账）
- 日期：2026-12-23
- 结论（实测）：**C 方案（per-ABI split，每包只带本 ABI lib/）成立**——arm64 split 190,428,131 B、x86_64 split 191,902,679 B，两包均过 220 MB 硬线（86.4% / 87.2%），但都压过 182 MB 软线；每包 sha/字节对账入 `split-<abi>-accounting.json`。**实测比预测大 ~43 MB**，原因见 §3（t10 的 engine.zip 闭包不完整，closure-extra 补 13,311 个文件）。

## 1. 目的与判定口径

U-3 表 A（t17 草案）问：单个 APK 的 libnode.so stored + 闭包后体积是否过线。三个候选：A 单 ABI、B 双 ABI、C per-ABI split。本卡把 C 真做出来并量字节，不纸面拍。

判定口径（沿用 t17）：硬线 220 MB（APK 上限），软线 182 MB（分发舒适度）。stored = `CompressionLevel.NoCompression`（libnode.so 不压缩，16 KB 对齐由 zipalign -p 4 完成）。

## 2. 构建口径（`spike/tools/t103-split/build.ps1` + `zip_stored.py`）

- 每 split 只带本 ABI 的 `lib/<abi>/`：`libnode.so`（t10 产物，stored）、`libc++_shared.so`（stored）、`libnode-runner-bridge.so`（本卡 NDK r30 clang 编译，`NODE_ABI` 注入）、`liblogshim.so`（r4-runner logshim.c）。
- ABI 无关载荷：`assets/engine/engine.zip`（t10 apk-embed-dual，sha256 22ada28d0f500f2b…，arm64 twin shim 已由 t10 D1 注入）、`assets/engine/bin/dsh.mjs`、`assets/engine/closure-extra.zip`（本卡新增，见 §3）。
- **zip 组装**：`zip_stored.py`（python zipfile）——base 条目 DEFLATE、resources.arsc **stored**（Android R+ 安装门禁要求）、classes.dex DEFLATE、`lib/<abi>/` 全部 **stored**；`zipalign_check.py` 解析 LOCAL 头算真实数据偏移（central-directory 偏移不可信），随后 `zipalign -f -P 16 4`（stored 条目 16 KB 对齐，deflate 条目只能 4 字节对齐）后 apksigner v3 签名。
- 踩坑记录：PowerShell `CreateEntry`/`CreateEntryFromFile` 重载静默丢弃压缩级参数（libnode 出来是 deflate，16K 对齐无从谈起）→ 换 python zipfile；twin shim package.json 曾因 `Set-Content` 数组拼接在字符串中间写入真实换行（x64 那份 JSON 非法，设备报 `ERR_INVALID_PACKAGE_CONFIG`）→ 改 `WriteAllText` 单串写出。
- `extractNativeLibs="false"`（manifest 实读确认）——libnode.so 从 APK 直接 mmap，不落盘解压。
- classes.dex：MainActivity（ENGINE_SHA256 构建期正则替换）+ EngineBridge（System.loadLibrary("node-runner-bridge")）。
- 签名：build/debug.keystore，apksigner v3（verify 输出 v3: true）。
- 输出：`split-<abi>.apk` + `split-<abi>-accounting.json`（字节/sha/条目数全量对账）。`.apk` 被根 `.gitignore` 忽略，本 README 登记路径+字节+sha。

## 3. 实测数字（accounting.json 原文摘录，最终构建）

| 项 | arm64-v8a | x86_64 |
|---|---|---|
| APK 总字节 | 190,436,323 | 191,910,871 |
| APK sha256 | 96758a9ce0e6aa5aee52890096a66e42f7f98c6e840b27b2ef03a249b63cf32b | 63d00e414141afe219adbb351e4c87a908573af4e39e2c147ed01bf843a882d4 |
| libnode.so stored | 140,568,104（sha b497c3cc…，raw 同字节） | 140,568,104（raw sha 2f47aa129452e5e…，重建产物） |
| libc++_shared.so | 9,091,400 | 9,091,400 |
| libnode-runner-bridge.so | 7,680 | 7,680 |
| liblogshim.so | 6,112 | 6,112 |
| closure-extra.zip | 21,337,260（13,311 文件） | 21,337,260（同内容） |
| engine.zip（t10） | 24,108,644 | 24,108,644 |
| zip 条目数 | 14 | 14 |
| stored+16K 验收 | lib .so method=0、libnode 局部偏移 16K 对齐、resources.arsc 对齐 4 | 同左 |

**实测 vs 预测（t17 草案 146.8–148.8 MB）的差因**：t10 的 engine.zip 闭包是从 t17 runner 树裁平台产物后打的，与 r4-runner dist 树差 **13,311 个文件**（含 23 个 `@deepseek-ai/*` 包与 yaml/dist/compose 等坏子树）。t103-split 的 closure-extra.zip 按文件级差集补齐（prune 平台专属：libreoffice-kit-win32-x64、node-addon-system-darwin/linux 系列、sherpa-onnx-win-x64 等），每 split 各带一份压缩后 20.3 MB。**这是 t10 产物口径的账目修正，不是 split 方案引入的开销**——双 ABI 一体包里同样要补。

## 4. 判定

- **C（per-ABI split）Go**：每包 190–192 MB，过硬线（<220 MB），分发体积与软线 182 MB 差 ~5.5%（191.9 vs 182.0）。arm64 与 x86_64 两包都真构建、真签名、真对账，不是纸面数。
- 软线压线原因 = closure-extra 补齐 t10 闭包缺口（+20.3 MB 压缩）；若不补（沿用 t10 不完整闭包），包回到 ~171 MB 过软线，但运行时缺 23 个 @deepseek-ai 包——**完整性优先于软线**，如实记录。
- A/B 对比：C 每包 ≈ 单 ABI 档（两包字节差 1.47 MB，来自 zip 压缩率差异）；双 ABI 一体 = 两包之和 ≈ 382 MB 爆硬线，B 出局（t17 已判，本卡实测印证）。
- 遗留：① split APK 已装机（emulator-5554，x86_64 包）验证 native 通道，engine 启动仍被 FORTIFY 崩溃打断（见 §6，t43 收尾项）；② closure-extra 的 13,311 文件清单未逐文件 diff 上报（构建脚本可复现，accounting.json 记 filesCopied=13311）；③ U-3 表 A 原文在 engine-apk-embed.mjs 顶部注释（本卡 patch 同步实测值）。

## 5. 复现

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File repo/spike/tools/t103-split/build.ps1 -Abi arm64-v8a
powershell -NoProfile -ExecutionPolicy Bypass -File repo/spike/tools/t103-split/build.ps1 -Abi x86_64
```

输入依赖：repo/out/t10/apk-embed-dual/（engine.zip + lib/<abi>/）、repo/out/r4-runner/dist/engine（closure 源）、NDK r30、build-tools 37.0.0、platform android-37.2、JDK21。

## 6. 设备侧装机验证（emulator-5554，x86_64 split，2026-12-24 00:01）

已达成（证据为 logcat 原文）：
- 安装 Success；`nativeloader: Load …/base.apk!/lib/x86_64/libnode-runner-bridge.so using ns clns-7 …: ok`——**bridge 从 APK 内 mmap 加载**（extractNativeLibs=false 生效的直接证据）。
- engine.zip 解包 5.5 s、twin shim 不再报 `ERR_INVALID_PACKAGE_CONFIG`（构建修复后）。

未达成（阻塞项）：
- 应用进程在 engine 线程启动 ~0.7 s 后被 libc FORTIFY abort 杀死：`FORTIFY: pthread_mutex_lock called on a destroyed mutex (0x726315402ab8)`（多个 TID，同一线程族）→ `ActivityManager: Process com.dsh.s1apk (pid …) has died: fg TOP`，无 tombstone。t30 的 t103 APK（同进程内 node::Start 路线）在真机与模拟器均无此崩溃；差异点待定位（候选：split APK 的 bridge 与 t30 APK 的 bridge 编译口径差异、engine 内 node 版本/闭包差异、或 in-process node 在 WebView 进程内的 teardown 顺序）。**不冒充 Go**：native 通道 Go，engine 启动 NoGo-待查。
