---
title: M2b t11 — real-device verification of virtual display end-to-end after t4/t5 (RESULTS)
date: 2026-12-27
device: OnePlus 7T Pro (d25353bb), LineageOS 24 / API 37
engine sha256: 22ada28d0f500f2bbdb7f81a462261839db5469ab8941e4e1d8f1c802f8800bb
apk: android/build/shell.apk (336586154 B, apksigner v3 Verifies, CN=DSH Dev)
deps: t4=7243c24 (createDisplaySeam real), t5=f75d5ce (DisplayOps + exec hardening)
owner: cap-auditor (t11)
---

# M2b t11 — verification results (post t4/t5 build)

Built with build.ps1 -Arm64Only -CompletePayload, installed -r on d25353bb, engine restarted
(entry http://127.0.0.1:41419/?token=..., adb forward tcp:18429 tcp:41419). Shizuku server running
(pid 23492), ShellAccess Ready, gate Available.

## Matrix results (PLAN.md section 3)

| # | Step | Result | Evidence |
|---|------|--------|----------|
| 1 | display count before | N=1 (displayId 0 only) | raw/t11-disp.txt |
| 2 | launch on background screen | PASS — tool result seq=86: 'launched com.android.settings on background display 3 (audio muting unavailable: per-app muting needs the shell service; the app stays audible)', isError=false | raw/t11-events.txt |
| 3 | display count after | PASS — N+1=2; virtual display 'DSH background screen' (displayId=3, uniqueId 'virtual:com.dsh.shell,10177,DSH background screen,1') | dumpsys display mViewports |
| 4 | app on virtual display | PASS — com.android.settings/.Settings in Display #3 (displayId=3 != 0), launchedFromPackage=com.dsh.shell | raw/act11.txt |
| 5 | muting appops PLAY_AUDIO | designed degradation — appops = allow; tool honestly reports 'audio muting unavailable: per-app muting needs the shell service; the app stays audible' (per-app muting needs the shell service = M2b-plus; never a global mute) | adb appops get + seq=86 |
| 6 | idle release (10 min) | PASS — launch at 02:39; at 02:55 dumpsys shows DISPLAY_IDS=1, no VIRTUAL viewport, no 'DSH background screen' — the idle reaper (IDLE_MS=10min, BackgroundScreen.kt scheduleReaper) released it | raw/t11-disp.txt + raw/t11-idle.txt |
| 7 | error path (Shizuku down) | PASS — server killed, fresh session tool result seq=86: 'launched com.android.settings (background screen unavailable: shell channel unavailable: Shizuku is installed but not running (it stops after a reboot); and unreachable: wireless debugging is off)', isError=false — launch still succeeds on the user's screen, lastDisplayError set | raw/t11-events-err.txt |
| 8 | JVM regression | PASS — FrshCheck 13/13, DisplayCheck 36/36, both exit 0 | raw/t11-jvm-regression.log |

## Commands

    pwsh -ExecutionPolicy Bypass -File android/build.ps1 -Arm64Only -CompletePayload   # APK 336586154 B, v3 Verifies
    adb -s d25353bb install -r android/build/shell.apk                                  # Success
    adb -s d25353bb shell 'am start -n com.dsh.shell/.MainActivity'                    # engine port 41419
    adb -s d25353bb forward tcp:18429 tcp:41419                                        # engine RPC
    # session/create + selectModel + prompt + session/events polling (cookie raw/t11-cookie.txt)
    adb -s d25353bb shell 'dumpsys display' ; 'dumpsys activity activities'            # display + placement
    adb -s d25353bb shell 'appops get com.android.settings PLAY_AUDIO'                 # allow (honest degradation)
    adb -s d25353bb shell 'kill 19284'                                                 # error path; server restarted pid 23492
    kotlinc JVM: FrshCheck + DisplayCheck                                              # 13/13 + 36/36

## Conclusion

FR-CAP-4 background screen verified end-to-end on the real device after t4/t5: app_launch
creates the virtual display 'DSH background screen', starts the target app on it
(displayId != 0), degrades honestly (audio muting unavailable without the shell service),
releases after the 10-minute idle, and never fails the launch when the background screen is
unavailable (error path falls back to the user's screen with lastDisplayError, isError=false).
JVM regression suites pass. Device left with Shizuku server running (pid 23492).