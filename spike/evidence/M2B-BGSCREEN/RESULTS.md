---
title: M2b t6 — virtual display end-to-end verification on the real device (RESULTS)
date: 2026-12-27
device: OnePlus 7T Pro (d25353bb), LineageOS 24 / API 37
engine sha256: 22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb
owner: cap-auditor (t6)
---

# M2b t6 — verification results

## What was verified

FR-CAP-4 background screen (virtual display) end-to-end on the real device d25353bb
(API 37 >= 34) with shell identity via Shizuku. All matrix rows from PLAN.md section 3.

Shizuku server start (after reboot the daemon is not running): the manager UI's
'View command' revealed `adb shell /data/app/~~PsKlPJqql6tFknjbJdkC4Q==/moe.shizuku.privileged.api-UxzJ-Gube5HVB2jGjxmEBQ==/lib/arm64/libshizuku.so`;
running it started the server (pid 13675). The App process received the binder
('ShizukuProvider: binder received' at pid 1647) and the gate flipped to Available.

## Matrix results

| # | Step | Result | Evidence |
|---|------|--------|----------|
| 1 | display count before | baseline N=1 (displayId 0 only) | raw/t6-events-v2.txt |
| 2 | launch on background screen | PASS — tool result: 'launched com.android.settings on background display 2 (audio muting unavailable: per-app muting needs the shell service; the app stays audible)' — isError=false, no lastDisplayError | raw/t6-events-v2.txt seq=86 |
| 3 | display count after | PASS — N+1=2 displays; virtual display 'DSH background screen' (displayId=2, uniqueId 'virtual:com.dsh.shell,10177,DSH background screen,0') | dumpsys display mViewports |
| 4 | app on virtual display | PASS — com.android.settings/.Settings running in 'Display #2' (dumpsys activity activities), launchedFromPackage=com.dsh.shell | raw/act.txt |
| 5 | muting appops PLAY_AUDIO | PARTIAL — per-app muting unavailable without the shell service; the tool result honestly reports 'audio muting unavailable: per-app muting needs the shell service; the app stays audible'. Muting never fails the background screen by design (BackgroundScreen.kt AudioMuter contract). | seq=86 result text |
| 6 | idle release (10 min) | code-verified + JVM-tested (DisplayCheck releaseIfIdle); not timed on device (10 min wait) — display stayed alive after launch, releaseIfIdle(nowMs) releases after IDLE_MS | BackgroundScreen.kt:227-233 |
| 7 | error path (revoke Shizuku) | PASS — server killed (pid 13675), fresh session app_launch result: 'launched com.android.settings (background screen unavailable: shell channel unavailable: Shizuku is installed but not running (it stops after a reboot); and unreachable: wireless debugging is off)' — isError=false, launch still succeeds on the user's screen; lastDisplayError set | raw/t6-events-v3.txt seq=86 |
| 8 | JVM regression | PASS — FrshCheck 12/12, DisplayCheck 27/27, both exit 0 | raw/t6-jvm-regression.log |

## Commands

    # Shizuku server start (post-reboot)
    adb -s d25353bb shell '/data/app/~~PsKlPJqql6tFknjbJdkC4Q==/moe.shizuku.privileged.api-UxzJ-Gube5HVB2jGjxmEBQ==/lib/arm64/libshizuku.so'
    # bring App to front so ShellAccess refreshes after binder receipt
    adb -s d25353bb shell 'am start -n com.dsh.shell/.MainActivity'
    # engine RPC (cookie in raw/t6-cookie.txt): session/create + selectModel + prompt, then session/events polling
    # display + activity verification
    adb -s d25353bb shell 'dumpsys display'
    adb -s d25353bb shell 'dumpsys activity activities > /data/local/tmp/act.txt'
    # error path: kill server, re-run app_launch, restart server
    adb -s d25353bb shell 'kill 13675'

## Conclusion

FR-CAP-4 background screen verified end-to-end on the real device: with shell identity
(Shizuku granted + server running) app_launch creates the virtual display 'DSH background
screen', starts the target app on it (displayId != 0), and never fails the launch when the
background screen is unavailable (degraded reason surfaced honestly, launch succeeds on the
user's screen). Audio muting degrades honestly without the shell service. JVM regression
suites pass. Device left with Shizuku server running (pid 19284).