---
title: M2b t6 runbook — virtual display end-to-end verification on the real device
date: 2026-12-27
device: OnePlus 7T Pro (d25353bb), LineageOS 24 / API 37 (USB + WiFi 192.168.31.157:5555 both attached)
owner: cap-auditor (t6), depends on t4 (createDisplaySeam) + t5 (display ops over shell channel)
---

# M2b t6 — virtual display end-to-end runbook

Preconditions: t4 (BackgroundScreen.createDisplaySeam real implementation) and t5
(DisplayOps + shell channel display ops) both committed and module-wide kotlinc clean.

## 1. Build + install

    pwsh -NoProfile -File C:/LOCAL/DSHA/repo/android/build.ps1 -Abi arm64
    adb -s d25353bb install -r C:/LOCAL/DSHA/repo/android/build/shell.apk

Signer CN=DSH Dev; verify: apksigner verify --verbose shell.apk (V3) + zipalign -c.

## 2. Boot the engine and capture the entry URL

Same flow as t69-retest.ps1 stage 1: launch the app, poll logcat for the engine port,
build entryUrl = http://127.0.0.1:<port>/?token=<token>. The engine carries the payload
sha256 in its boot banner — record it (engine.zip sha256 must equal
22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb, README value;
verified 2026-12-27 01:51).

## 3. Verification matrix (real device, API 37 >= 34)

| # | Step | Command / call | Expected |
|---|------|----------------|----------|
| 1 | display count before | adb shell dumpsys display | grep -c 'mDisplayId' | baseline N |
| 2 | launch on background screen | tool/call app_launch {package: com.android.settings} with shell identity (Shizuku granted) | tool/result contains no lastDisplayError; virtual display created |
| 3 | display count after | dumpsys display | N+1, name 'DSH background screen' (grep 'DSH background') |
| 4 | app running on virtual display | adb shell dumpsys activity activities | grep -A2 com.android.settings | displayId != display 0 |
| 5 | muting | appops get com.android.settings PLAY_AUDIO via engine call or adb shell appops | mode ignore while launched |
| 6 | idle release | wait IDLE_MS (10 min) or invoke releaseDisplay path | display count back to N; appops restored (allow) |
| 7 | error path | attempt with shell channel unavailable (revoke Shizuku) | lastDisplayError set, launch still succeeds on user screen |
| 8 | regression | FrshCheck + DisplayCheck JVM suites | all pass |

Evidence: RESULTS.md in this directory following the M2A-CAP4 format
(front-matter: title/date/device/engine sha/session; sections: what was verified,
commands, outputs, conclusion). Raw command outputs under raw/.

## 4. Known pitfalls

- adb shell Select-String fails — pipe raw text to PC and parse there.
- Pulling device JSON: run-as + cat; Set-Content -Encoding ascii destroys CJK — generate evidence docs PC-side.
- Engine dedups turns by rpcId — re-send with a fresh rpcId to trigger a new turn.
- Engine restart between matrix rows if needed: adb shell am force-stop <pkg> then relaunch.
- Do NOT rebuild engine.zip while t6's build.ps1 run is in flight (serialization discipline).
