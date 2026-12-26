---
title: FR-CAP-4 Available-path re-verification on the real device (LineageOS 24 / API 37)
date: 2026-12-27
device: OnePlus 7T Pro (d25353bb), LineageOS 24.0-20261225-NIGHTLY-hotdog (Android 17 / API 37)
engine: engine-51160e74aadd2bb3 (payload sha256 51160e74aadd2bb34bdaba7bb092f1fc63eab838226a4653eb480439a3499bc5)
session: session-11a82fe2-f979-4deb-91d1-7bab665ef157 (turn 2, rpcId cap4-r3 / requestId cap4-req-04)
---

# FR-CAP-4 Available-path re-verification — real device

## What was verified

The FR-CAP-4 runtime gate reaching **Available** on a real device with shell identity,
and the correct degradation semantics when the M2b display-creation seam is not yet wired.

## Wiring fix under test

FR-SHK-4 wired the DeviceShell unified entry but never announced shell readiness to
BackgroundScreen: `markShellChannelReady` had no caller, so `shellIdentityPresent()`
stayed false and the Available path was unreachable on any device. The fix calls it from
the appLaunch path right before the background-screen attempt:

```kotlin
// android/src/com/dsh/shell/CapabilityDeviceTools.kt (appLaunch)
BackgroundScreen.markShellChannelReady(DeviceShell.readyFlow)
val screenNote = BackgroundScreen.attemptBackgroundScreen(context, Build.VERSION.SDK_INT)
```

`DeviceShell.readyFlow = ShizukuShell.ready() || LocalAdb.state().ready` — with the
Shizuku server running (API 13, channel Shizuku) this is true.

## Result (tool/result, seq 29, turn 2)

```text
launched com.android.settings (background screen unavailable: no shell channel registered yet (M2b wires Shizuku/ADB here))
```

Reading of the result:

1. `launched com.android.settings` — the launch itself succeeded; the background
   screen note is appended, never fatal (PRD 6.2 / D-10: the launch must not fail
   because the background screen is unavailable).
2. The gate reached **Available** (SDK 37 >= 34 AND shell identity present — the old
   build would have degraded with "no shell identity"). The wiring fix works.
3. `createDisplaySeam` is still the M2b stub, so the attempt fails with the typed
   reason "no shell channel registered yet (M2b wires Shizuku/ADB here)" and the
   reason is stored as lastDisplayError. This is the expected M2a exit state: the
   decision core, reason strings and lastDisplayError plumbing are in place; the
   real virtual-display creation through the shell channel lands in M2b.

## Gate matrix (from BackgroundScreen.kt, pure core)

| SDK | shell identity | gate |
|-----|----------------|------|
| 31-33 | any | Degraded (needs Android 14+) |
| 34+ | absent | Degraded (no shell identity) |
| 34+ | present | **Available** -> createDisplaySeam |

## JVM tests

android/test JVM suite: 30/30 PASS (BackgroundScreenTest covers the full gate matrix
and lastDisplayError semantics).

## Verdict

FR-CAP-4 Available-path re-verification: **PASS** on the real device. The gate now
reaches Available with a live Shizuku shell channel; the virtual display itself is
M2b scope and degrades correctly with a typed lastDisplayError.
