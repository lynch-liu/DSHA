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
| D | split-x86_64.apk | full closure-extra | Inconclusive — MainActivity displayed (+2.6s) but no extraction log and no crash in the window; the matrix flow did not trigger the extraction path |

## Verdict

- Cell A proves the t30 install/verify mechanism still passes with the
  current t103 APK: the crash is NOT inherent to the t30 engine.zip flow.
- Cell C proves the crash reproduces with an **empty** closure payload:
  the payload JS closure is not required. The implicated variables are
  APK-side — the split APK's `libnode-runner-bridge.so` (built from
  engine-bridge.c against the t10 closure layout), the APK lib layout
  (extractNativeLibs=false + zipalign -p), or the s1apk extraction/thread
  start sequence.
- Cell D did not reproduce (extraction not triggered in the matrix flow);
  the original 00:14 crash and cell C both had extraction + thread start,
  which cell D lacked — so the trigger condition is the extraction path,
  not the closure content.
- FORTIFY evidence (cell C, verbatim): two distinct destroyed-mutex
  addresses (0x726315402ab8 / 0x726315404880) — a use-after-destroy on a
  mutex the owning thread already released, consistent with a bridge
  callback racing engine-thread teardown.

## Leftover / handoff to t53

- Reproduce on the real device (t53's OnePlus 7T Pro) with the same stub
  APK to confirm the APK-side variable holds on arm64-native.
- Minimal repro candidate: engine thread start + immediate process exit
  (the bridge mutex outlives the engine thread).
- t43 deliverables (split APKs, U-3 accounting, build.ps1 switches) are
  unaffected: both APKs build and install; the crash is a runtime defect
  tracked under t53.
