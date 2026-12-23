# T103 · engine.zip 运行时安装矩阵（t30，2026-12-23）

## 目的

在**应用进程**（非 shell 域）里实测「engine.zip 运行时解包安装 + current 指针切换 +
崩溃半态恢复」四类时序，产出 T103 落地口径：指针文件位置与格式、原子切换机制、
symlink 选型、残留处理、半态恢复判定。设备：x86_64 模拟器 emulator-5554（单实例；
5556 双实例同 avd 二次起失败），应用进程为 **arm64-via-libndk_translation**
（生产 ABI 翻译档；真机矩阵待另立卡）。装载布局口径与队长并入项（exec/dlopen 分开写、两件套闭包、
U-3 不预设）均已落位。

## 环境

- 宿主：Windows 11，i7-10700KF；模拟器 x86_64（VT-x 软件回退档，见 EMU-1 证据）
- NDK r30（JDK 21，build-tools 37.0.0，platform android-37.2）
- 引擎产物：**真件** `repo/out/t10/zip/engine.zip`（24,108,644 B，SHA256
  `22ADA28D0F500F2BBDB7F81A462261839DB5469AB8941E4E1D8F1C802F8800BB`，3260 文件，
  全部条目在 node_modules 下 = **JS 闭包**；native libs 不在 zip 内，走 APK lib/ 侧，
  按版本目录按 ABI stage——见「装载布局」）；
  arm64 libnode 取 `repo/engine/prebuilts/arm64-v8a/libnode.so`（DT_NEEDED 含 liblog.so）
- APK：`spike/tools/t103-install/build.ps1 -Arm64Only` 产出（debuggable，
  `com.dsh.t103`，仅含 `libt103inst.so` + `libt103log.so` shim，libnode/libc++
  **不内嵌**——解包侧原型，走 preload 通道，见根因链）

## current 指针口径（本卡定稿）

| 项 | 口径 |
|---|---|
| 位置 | `files/engine-current`（app 私有目录，app_data_file 域） |
| 内容 | engine.zip SHA256 前 16 个 hex 字符（如 `22ada28d0f500f2b`），读时 trim |
| 原子写 | tmp 文件 + write + fsync + rename 覆盖 + 目录 fsync（write_current） |
| 加载路径 | `files/engine` → **symlink** → `files/engine-<sha16>`（D2 兄弟目录布局） |
| 安装序列 | staging=`files/engine-staging/<sha16>` → 解包全部文件 → rename 到 `files/engine-<sha16>` → 写 `.installed` → native finishInstall（write_current → repoint symlink → GC） |
| GC | 保留 current + previous，删其余 `engine-*`；staging 残留每次安装前清 |

## symlink 选型（候选 A，理由）

D-3 §9 实测结论：runner DT_RUNPATH 固定绝对路径，`$ORIGIN` 展开不通用，三候选里只有
**A（symlink 版本指针）**能保住「engineDir 带版本 hash + 原子切换」。本卡两处补证：
1. app 沙盒 SELinux Enforcing 下 symlink 可加载（t26/t29 证据链，app_data_file 域
   symlink PASS、`ls -Z` 同标签无断裂）；
2. 本卡 symlink 漂移自愈实测：`BOOT: symlink drift (->engine-nope), healing ->
   engine-22ada28d0f500f2b`（H2 注入后下一启动自动修复）。

## 四类时序实测（5554 单实例；计时数字标注 load-free / contended）

**最终跑次（load-free 自检：bash/ninja=0、.build-x86_64 最新写入 14:10:54 早于跑次开始 7 小时）**
APK = arm64-only（E15699845F202024E866B68DA19C110A17ADA876BCD9CB67CE44CD70F37F1997），
5556 双实例同 avd 二次起失败（疑似 avd 数据盘锁，队长两次尝试 pid 38740/40536 均止于
backend argv 行）——矩阵为单实例，如实记录。

| # | 场景 | 结果 | 关键日志（原文见 raw/t30-5554.txt） |
|---|---|---|---|
| 1 | 首启解包 v1（3260 文件，sha16=22ada28d0f500f2b） | PASS | `install: engine.zip sha256=22ada28d0f500f2bbdb7f81a… sha16=22ada28d0f500f2b` → `unpacked 3260 files -> staging/22ada28d0f500f2b` → `renamed -> files/engine-22ada28d0f500f2b` |
| 2 | boot v1（dlopen 校验） | PASS | `BOOT: current=22ada28d0f500f2b dir exists` + `symlink consistent` + `VERIFY PASS: resolved=/data/user/0/com.dsh.t103/files/engine/libnode.so` + `BOOT: VERIFY PASS sha=22ada28d0f500f2b` |
| 3 | 切换 v1→v2（3261 文件，sha16=4d3967001c125504） | PASS | `SWITCH: current+symlink -> 4d3967001c125504 (prev=…)` + `SWITCH: VERIFY PASS sha=4d3967001c125504` |
| 4 | 回滚 v2→v1 | PASS | `SWITCH: current+symlink -> 22ada28d0f500f2b (prev=4d3967001c125504)` VERIFY PASS |
| 5 | 崩溃半态：mid_unpack SIGKILL | PASS | `install: KILLPOINT mid_unpack reached (3 files written) -> SIGKILL`；残留仅 staging 部分目录，current/symlink 未动；boot v1 完好 VERIFY PASS。**ActivityManager 自动重启被 kill 的安装进程（kill 风暴，每 ~150ms 一轮，实测 22:08:40–22:10:10 持续）——生产安装器需「安装中」持久标记 + 启动检测** |
| 6 | 崩溃半态：H1 current 指向不存在目录 | PASS（正确判死） | `BOOT: current sha=deadbeefdeadbeef -> engine dir missing: DETERMINISTIC FAILURE`（原型无 assets 回退，生产按 D-3 走内置兜底） |
| 7 | 崩溃半态：H2 symlink 悬空 | PASS（自愈） | `BOOT: symlink drift (->engine-nope), healing -> engine-22ada28d0f500f2b` + VERIFY PASS |
| 8 | 崩溃半态：after_current（current 已写、symlink 未 repoint） | PASS（自愈） | 残留 current=4d3967001c125504、symlink→v1；下一启动 `symlink drift (->engine-22ada28d0f500f2b), healing -> engine-4d3967001c125504` + VERIFY PASS |
| 9 | 恢复重装 v2 + boot | PASS | 重装后 current/symlink/VERIFY 全绿（recovery boot VERIFY PASS sha=4d3967001c125504） |

**dlopen 通道结论（本卡最有价值的实测）**：arm64-via-libndk_translation 进程内，
`files/engine/libnode.so`（经 symlink）+ preload libc++_shared.so（RTLD_GLOBAL）+
preload /system/lib64/liblog.so ⇒ dlopen RTLD_NOW 全绿。零层 ABI 校验教训保留：
dlopen-by-path 强制机器类型一致，应用进程必须 arm64（arm64-only APK），
「x64 进程 + arm64 引擎」不可行。

## dlopen 根因链（本卡最有价值的实测）

libnode.so（arm64 构建，DT_NEEDED = `libc++_shared.so, libm.so, libdl.so, libc.so,
liblog.so`，llvm-readelf，无 RUNPATH）。

**零层（ABI 不匹配教训）**：dlopen-by-path 强制机器类型校验——x86_64 进程 dlopen
arm64 libnode 报 `is for EM_AARCH64 (183) instead of EM_X86_64 (62)`。⇒ 应用进程本身
必须是 arm64（arm64-only APK + libndk_translation），不能「x64 进程 + arm64 引擎」。
（raw 14:41 现场。）

**第一层失败**（修复前）：`library "libc++_shared.so" not found: needed by
…/engine-22ada28d0f500f2b/libnode.so in namespace clns-7`。
- 区分性证据 1（nativeLibraryDir 侧）：`ls /data/app/~~*/com.dsh.t103-*/lib/` =
  **只有 libt103inst.so/libt103log.so** —— 原型 APK 按设计不内嵌 libc++_shared.so
  （解包侧原型），「APK 内嵌缺失」不是本用例成因；
- 区分性证据 2（解包侧）：`ls files/engine-22ada28d0f500f2b/` 实证 libc++_shared.so
  9,091,400 B 在位（staging 修正后）；
- 结论：**preload 通道成立但作用域不对** —— dlopen-by-path 注册的库默认 RTLD_LOCAL，
  符号不进全局作用域，libnode 的 DT_NEEDED 解析看不到它。修复 = preload 改
  `RTLD_GLOBAL|RTLD_NOW`（`raw/02-fix-channels.txt`）。

**第二层失败**（第一层修复后）：`cannot locate symbol "__android_log_print"
referenced by …/engine-22ada28d0f500f2b/libnode.so`。
- 根因：t10 构建的 **x86_64** libnode.so 没有 DT_NEEDED liblog.so（t15/t9 的构建有，
  见 docs/RUNBOOK-device.md:L682）——arm64 构建（`repo/engine/prebuilts/arm64-v8a`）
  有该依赖；
- 修复（已实测闭环）：换 arm64 构建 + preload `/system/lib64/liblog.so`（进程内已
  映射，幂等）+ RTLD_GLOBAL ⇒ `BOOT: VERIFY PASS`（raw 22:04:21）；
- **生产修复在引擎构建侧（link -llog）**——spike 侧管不到，已回报队长。

## 装载布局（队长口径并入，2026-12-23）

- **exec 与 dlopen 分开写**：`exec` 在 app 域被 SELinux 拒（`execute_no_trans` denied，
  证据 spike/evidence/S-1/apk-form/README.md 结论 1，commit 70d7728）；`dlopen` 可用。
  生产装载 = **进程内托管**（libnode-runner-bridge.so 进 jniLibs →
  System.loadLibrary → daemon 线程 node::Start），不走 exec 通道；
- **两件套闭包**：engine.zip（JS 闭包）单独**不完整**（缺 23 个 @deepseek-ai 包含
  cordis-plugin-group、yaml composer.js、node-addin-require-builtin 无 android
  prebuild）——装载对象 = engine.zip + closure-extra.zip；
- **U-3 不预设**：解包通道对 stored/deflated 条目一视同仁（ZipInputStream 直解），
  不依赖 AAB per-abi split（U-3 候选 C）或 stored 单 ABI（候选 A）的装配结论。

## 遗留

1. ActivityManager 自动重启 kill 掉的安装进程（kill 风暴）——生产安装器需要
   「安装中」持久标记 + 启动时检测（本卡以 30s 窗口规避，未实现标记）；
2. t10 x64 libnode 缺 DT_NEEDED liblog.so——引擎构建侧待修（arm64 构建无此问题）；
3. 本卡全部在 arm64-via-translation 翻译档；真机（生产 ABI 无翻译层）矩阵待另立卡
   （真机 d25353bb 归 native2 U-2 独占，队长裁定）；
4. GC 保留 previous 一版；多版本回滚窗口生产按 D-3 调；
5. run.ps1 的 `cp /data/local/tmp/liblog.so` 因 shell 域读不了 system lib 而 Permission
   denied（非致命：preload 直接 dlopen /system/lib64/liblog.so），非零退出码由此而来；
6. 模拟器启动受沙盒限制：workspace-write 沙盒内起的模拟器建不了
   `.android` 控制台锁（error 5），adb 桥不稳——必须由非沙盒 shell 起
   （EMU-1 冷启动 +69s 即非沙盒跑次）。

## 命令

```
powershell.exe -NoProfile -ExecutionPolicy Bypass -File build.ps1 -Arm64Only   # 产 arm64-only APK
powershell.exe -NoProfile -ExecutionPolicy Bypass -File run.ps1 -Device emulator-5554 -Abi arm64
# 同款对 emulator-5556；跑前按 loadfree-check.md 自证负载干净
```

## 真机矩阵（t50，2026-12-23，d25353bb / OnePlus 7T Pro / Android 12 / arm64-native / SELinux Enforcing）

- 卡：t50（真机 dlopen 矩阵，依赖 t30 + native2 U-2 设备交接）
- 运行器：`spike/tools/t30-device/run-real.ps1`（t30 run.ps1 真机口径：每模式 wall-clock 计时轮询 logcat，libc++_shared preload 保留、无 ndk_translation 链）
- 原始输出：`raw/t30-real.txt`
- 环境注记：loadavg 进组 2.76、跑后 4.62（x64 重建 job 在跑，计时数字标 load 状态）；getprop ro.product.cpu.abi=arm64-v8a、native.bridge 空（真机无翻译层）

### 时序实测（first-T103-line，含 am start + Activity 创建 + 首条日志）

| 步骤 | 实测 | 备注 |
|---|---|---|
| install v1（3260 文件解包 + staging + rename + current） | 2.3 s | sha16=22ada28d0f500f2b；am start 首次 Status: timeout（10 s 窗，冷启动） |
| boot verify v1 | 2.2 s | BOOT→VERIFY PASS 间隔 10 ms（dlopen 本身 10 ms 级） |
| install v2 | 2.2 s | sha16=f7e986bc75145bd2 |
| switch v1→v2 | 2.3 s | SWITCH 完成→VERIFY PASS 18 ms |
| boot after switch | 2.2 s | VERIFY PASS sha=f7e986bc75145bd2 |
| rollback v2→v1 | 2.2 s | 回滚后 VERIFY PASS sha=22ada28d0f500f2b |
| boot after mid_unpack kill | 2.2 s | 见下 kill 风暴 |
| boot H1（current=deadbeef…） | 2.1 s | 确定性失败（见下） |
| boot H2（symlink 悬空） | 2.1 s | 自愈（见下） |
| recovery boot | 2.3 s | VERIFY PASS + ls -Z app_data_file:s0:c37,c257,c512,c768 |

### 四类时序结论（真机 vs 模拟器口径）

1. **dlopen VERIFY 直接原生 arm64 跑通**：真机无翻译层，`VERIFY PASS: resolved=…/files/engine/libnode.so`，preload libc++_shared（RTLD_GLOBAL）+ t103log shim 链原样有效——与模拟器结论一致，且去掉了翻译层变量。
2. **switch/rollback 原子性**：真机 `SWITCH: current+symlink -> f7e986bc75145bd2 (prev=22ada28d0f500f2b)` + 新进程 VERIFY PASS 跟随；回滚同理。symlink 指针语义在真机 Enforcing 下成立（与 t25/t26 模拟器结论一致，真机无新增限制）。
3. **mid_unpack kill 风暴在真机同样复现**：SIGKILL 后 ActivityManager 每 ~200 ms 自动重启安装进程（12 轮），与模拟器行为一致——生产安装器需要「安装中」持久标记，本卡 120 s 轮询窗规避。
4. **H1（current 指向不存在目录）**：真机实测 `BOOT: current sha=deadbeefdeadbeef -> engine dir missing: DETERMINISTIC FAILURE (assets fallback not implemented in prototype)`——无 previous 可回滚（首装未留 prev）时确定性失败，口径与模拟器一致；assets 回退未在本原型实现（生产按 D-3 走 factory 基线）。
5. **H2（symlink 悬空）自愈**：`BOOT: symlink drift (->engine-nope), healing -> engine-22ada28d0f500f2b` + VERIFY PASS——真机 Enforcing 下 symlink 重指放行（与 t26 app 域结论一致）。
6. **after_current killpoint 本轮未触发**：真机 install 完成过快（sha16 日志后未见 KILLPOINT after_current 行），residue 显示既有 symlink+current 原样、boot PASS——该半态注入在真机未复现（模拟器 t30 已覆盖语义），如实记录。
7. **真机冷启动对主机争用不敏感**（native2 t49 结论，491/457/467 ms 与主数同量级）——本卡计时数字在 loadavg 2.76–4.62 下测得，与无争用口径同量级。

### 遗留

- 真机 APK 为 t103-test.apk（arm64-only 构建，sha256 78A2FB52…）；install 完成日志行（rename/current written）本构建未输出，完成性由后续 BOOT VERIFY PASS（sha 匹配）佐证；
- after_current killpoint 真机复现待补（模拟器已覆盖）；
- H1 的 assets 回退属生产实现（D-3 factory 基线），原型按设计不实现。
