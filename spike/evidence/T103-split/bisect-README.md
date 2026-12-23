# T103-split bisect: t43 split APK crash vs t30 baseline (2026-12-24)

## Purpose

t53 (captain) hit a FORTIFY `pthread_mutex_lock called on a destroyed mutex`
crash on the real device with the t43 split APK. This matrix bisects the
crash along root-cause axes: {t30 t103-test.apk, t43 split-x86_64.apk} x
{t30 engine.zip payload, t43 closure-extra payload} on emulator 5554
(x86_64-native app process), plus an empty-closure stub to isolate the APK
side. Raw logs: matrix-A.txt / matrix-C.txt / matrix-D.txt (this dir).

## Environment

- Emulator 5554 (x86_64-native app process; arm64 libnode cannot load here)
- t103-test.apk (t103-install build, sha256 642538B5ABD02514… at cell A time)
- split-x86_64.apk (t103-split build, full closure-extra, sha256 98d70d5c…)
- split-x86_64-stub.apk (-StubClosure: closure-extra.zip asset replaced by an
  empty zip, 173,282,263 B, sha256 7d969f63… — isolates the APK-side variable)

## Commands

```
matrix.ps1 -Device 5554 -Cell A -PreStart   # t103 APK + t30 engine.zip
matrix.ps1 -Device 5554 -Cell C -PreStart   # split APK + stub (empty closure)
matrix.ps1 -Device 5554 -Cell D -PreStart   # split APK + full closure
```

Cell setup (both APK families): uninstall -> install -> install flow
(am start -e mode install -e sha 22ada28d0f500f2b; t103 APK unpacks
engine.zip, s1apk APK extracts assets/engine) -> force-stop -> clean boot
with staged runtime libs (libc++_shared.so x86_64, libnode.so x86_64,
liblog.so from /system/lib64 into files/engine/, t30 run.ps1 [2] 口径).

## Results

| Cell | APK | Payload | Outcome |
|------|-----|---------|---------|
| A | t103-test.apk | t30 engine.zip (no closure) | **VERIFY PASS** — BOOT current/symlink consistent, dlopen PASS (baseline intact) |
| C | split-x86_64-stub.apk | empty closure-extra | **CRASH** — `s1apkform: engine extracted` -> `engine thread started` -> nativeloader loads bridge ok -> `FORTIFY: pthread_mutex_lock called on a destroyed mutex (0x726315402ab8)` -> process died |
| D | split-x86_64.apk | full closure-extra | **CRASH (reproduced)** — `engine extracted` + `engine thread started` -> nativeloader loads bridge -> FORTIFY destroyed-mutex x4 (0x726315402ab8 x2, 0x726315404880, 0x726022f68570) -> process died; the earlier "inconclusive" was an 8s matrix window too short for the ~7s extraction path (rerun with a 15s window + run-as /proc/<pid>/maps capture) |

## Verdict

- Cell A proves the t30 install/verify mechanism still passes with the
  current t103 APK: the crash is NOT inherent to the t30 engine.zip flow.
- Cell C proves the crash reproduces with an **empty** closure payload:
  the payload JS closure is not required. The implicated variables are
  APK-side — the split APK's `libnode-runner-bridge.so` (built from
  engine-bridge.c against the t10 closure layout), the APK lib layout
  (extractNativeLibs=false + zipalign -p), or the s1apk extraction/thread
  start sequence.
- Cell D (rerun, 15s window) reproduces the crash with the FULL closure
  payload: the trigger condition is the extraction path + engine-thread
  start (the ~7s extraction completed inside the window this time), not
  the closure content. Cell C (empty closure) + cell D (full closure) both
  crash, cell A (t30 flow, no extraction) passes — the APK-side
  extraction/thread sequence is the implicated variable.
- /proc/<pid>/maps evidence captured during cell D (run-as, before death):
  `725fcf3c4000-725fd0a3d000 r--s 011c4000 00:01 52147 /data/app/~~jYlL0i3BnQdZ8l9hKw6YJA==/.../base.apk`
  — a 17.6 MB read-only shared mapping straight from base.apk: libnode.so
  is mapped IN the APK (extractNativeLibs=false holds), no on-disk
  extraction of libnode. The JS closure payload is extracted to
  files/engine/ (the crash's `engine extracted` line).
- FORTIFY evidence (verbatim): two distinct destroyed-mutex addresses
  (0x726315402ab8 / 0x726315404880) — a use-after-destroy on a mutex the
  owning thread already released, consistent with a bridge callback
  racing engine-thread teardown.

## t53 follow-up (2026-12-24 01:04–01:14): libnode 构建件不是变量 + twin shim 缺陷修复 + 真机免疫

### 实验③: cell C × b497c3cc 旧 libnode (captain 授权, 换件可逆)

`engine/prebuilts/x86_64/libnode.so` 2f47aa12 ↔ `out/t17-x64-audit/libnode.so` b497c3cc
(同尺寸 140,568,104 B)，5554 cell C 三次启动全部照崩（00:48:48 / 00:52:15 / 01:04:52，
地址 0x726315402ab8 双线程同现 + 0x726022f68570 / 0x726315404880 同签名）。跑完换回
2f47aa12（RESTORE OK 校验）。⇒ **libnode 构建漂移不是变量**（两版都崩）。

### cell D 复跑 × fixed shim × 当前 libnode —— 仍崩

01:13:38 cell D（shim 已修、libnode 2f47aa12）同签名崩溃。⇒ 与 twin shim、closure
载荷、libnode 构建均无关。

### twin shim 语法缺陷（真机 full closure 首跑失败根因，已修）

`build.ps1` 双引号 here-string `@"..."@` 把模板字面量转义坏：`abi: \`node-v${...}\``
落盘成 `abi: \node-v,`（642→630 B，JS 语法坏）→ loader 报
`No usable native binding found for node-addon-require-builtin-android-arm64 (auto)`
→ dsh-app-boot fatal。修复：改单引号 here-string `@'...'@`（build.ps1 L128-147），
shim 与 t10 assemble-engine-flat.py L168-201 逐字一致（641 B，模板字面量完好）。
修复后真机 full closure 直达 engine ready。

### 真机 d25353bb (arm64-native) —— 免疫

- stub closure (cell C 口径, cd01c2f1…)：engine extracted → thread started →
  bridge ok → node::Start 进入 → ERR_MODULE_NOT_FOUND（stub 预期）→ rc=1 干净退出。零 FORTIFY。
- **full closure (099893544cd9…, fixed shim)：engine extracted → thread started →
  bridge ok → `engine ready, loading http://127.0.0.1:8788/` → dsh web 服务器在 app 内
  起来（`dsh web: http://127.0.0.1:8788/?token=…`）→ WebView 起 sandboxed_process0
  载页。进程存活，零 FORTIFY。full S-1 前端×WebView 冒烟在真机走通。**

### 最终矩阵（t53 收口口径）

| 变量 | 取值 | 5554 x86_64 译制 | d25353bb arm64-native |
|---|---|---|---|
| libnode 构建 | b497c3cc 旧 | 崩 ×3 | — |
| libnode 构建 | 2f47aa12 当前 | 崩 (C/D/复跑) | 不崩 (full closure 直达 engine ready) |
| closure | stub | 崩 | 不崩 (rc=1 干净退出) |
| closure | full | 崩 (fixed shim 复跑仍崩) | 不崩 (engine ready + web server) |
| libnode 加载路径 | APK 内 mmap (split) | **崩** | 不崩 |
| libnode 加载路径 | files 提取 + dlopen (t30/t50 口径) | 不崩 (t30 全绿) | 不崩 (t50 全绿) |

**判定：崩溃 = x86_64 ndk_translation 译制 × APK 内 mmap libnode 的组合产物**；
与 libnode 构建漂移、closure 载荷、twin shim 无关。arm64-native 真机免疫（full
closure 全链路走通）。t30/t50（files 提取 + dlopen）两条线从不崩 —— 佐证
「APK 内 mmap × 译制」是唯一崩点组合。原始输出：raw/t53-matrix.txt。

## Leftover / handoff

- t53 修复方向据此收窄：不需要 libnode 重建（arm64 同源可复现已由 t54 正证）；
  x86_64 译制下的 APK 内 mmap 崩溃若要 dev-loop 便利，可沿用 t30/t50 的
  files 提取 + dlopen 口径（已证不崩），或单列模拟器译制专项。
- t43 deliverables (split APKs, U-3 accounting, build.ps1 switches) are
  unaffected: both APKs build and install; the runtime crash is scoped to
  x86_64 emulation + in-APK mmap and tracked under t53.
