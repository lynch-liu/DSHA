# M2a · FR-SHK-1..5 Shizuku/ADB enhancement — record (PRD 6.6)

Task t2 [t-shk]. Implementation in `android/src/com/dsh/shell/` (Kotlin, no Gradle —
built by `android/build.ps1`). Ported from DSH-Android (Apache-2.0, github.com/jackwener/DSH-Android).

## Bundled Shizuku APK (FR-SHK-1)

- File: `android/assets/shizuku/shizuku.apk` (2571773 B, staged into the APK by build.ps1 4c)
- Source: Shizuku v13.6.0 r1086 release (official, github.com/RikkaApps/Shizuku/releases)
- sha256: `6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f`
- Signer cert sha256: `268b5590e868fb08bae7e0ac413564cd1ff88f5ccff74af9dbd0dc918e30db30`
  (CN=Rikka, RSA-2048, APK signature scheme v2; recorded at build time in ShizukuInstaller
  and verified at install time against the running server's reported signature)
- Shizuku client lib: `android/libs/shizuku/shizuku-api-13.1.5.jar` (dev.rikka.shizuku:api:13.1.5)
  sha256 `4def9bde498ef8626614c2fc5db9af4749c86f16f6c33e3f5658d35e70bab59b`

## Per-FR status

| FR | Scope | Status |
|----|-------|--------|
| FR-SHK-1 | bundled official APK one-tap install (PackageInstaller session; build-time hash + signature check) | implemented: ShizukuInstaller (state machine: idle → installing → installed), verifyBundled() recomputes sha256 + compares signer cert; manifest adds REQUEST_INSTALL_PACKAGES + <queries> |
| FR-SHK-2 | wireless-debug boot-start guide (13.6+/Android 11+) | implemented: ShellAccess.bootTipApplicable (SDK>=30 && atLeast(13.6)), one-shot Toast in MainActivity.onResume, dismiss persisted in prefs |
| FR-SHK-3 | self-connect ADB (mDNS pair/connect, SPAKE2, notification RemoteInput code, pm grant WRITE_SECURE_SETTINGS, 3min idle disconnect, state machine) | implemented: LocalAdb 6-state machine (Unsupported/NotPaired/Off/Connecting/Ready/Unreachable), AdbMdns (_adb-tls-connect/_adb-tls-pairing), AdbPairing SPAKE2 + code via AdbPairingNotifier (RemoteInput) + AdbPairingReceiver, AdbConnection (frame + key), IDLE_MS=3min close, RETRY_AFTER_MS=20s |
| FR-SHK-4 | DeviceShell unified entry (Shizuku first, else ADB, via= label, binder-only caps flagged) | implemented: DeviceShell.channel() picks Shizuku (ready) else ADB else null; ShellResult.via = "Shizuku"/"ADB"; ShellUserService binder + IShellService.aidl; CapabilityTools.adb_shell emits via=; binder-only capabilities (screen capture etc.) flagged in hub descriptors |
| FR-SHK-5 | Shizuku-required calls show Shizuku card when not ready | implemented: adb_shell catches ShellUnavailableException → Outcome.err("shizuku_not_ready", DeviceShell.reason(), display) — same card path as permission_missing; shizuku_status/shizuku_install/adb_pair tools for the card's actions |

## API31-33 degradation（~~minSdk stays 31~~ → D-11 后 minSdk=34，API<34 分支实际不可达，门控保留为防御性代码）

~~minSdk stays 31~~ → D-11 后 minSdk=34; all gating is runtime: ShellAccess.classify maps old server (<11) to
Unsupported, manager absent to NotInstalled; LocalAdb maps missing mDNS records to
WirelessDebuggingOff with a user hint. No feature raises minSdk (~~minSdk=31, D-4~~ → **D-11（2026-12-27）后 minSdk=34**).

## JVM self-check

`android/test/com/dsh/shell/FrshCheck.kt` (13 checks, all PASS): ShellAccess.classify
probe mapping, atLeast version boundary, LocalAdb.failed exception mapping.
Run: kotlinc -cp build/classpath-combined.jar (srcs + test) → java com.dsh.shell.FrshCheck.

## Emulator verification

Pending: emulator install + shizuku_status / adb_pair flow (captain-scheduled, real device
d25353bb serialized after emulator pass).
