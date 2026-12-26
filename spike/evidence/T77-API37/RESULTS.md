# T77 + T73 on LineageOS 24 (API 37) - real device rerun (2026-12-26 20:30)

Device: d25353bb (OnePlus HD1911 / OnePlus7TPro, LineageOS 24.0-20261225-NIGHTLY-hotdog, Android 17 / API 37), app com.dsh.shell, engine engine-e72900e8681c51d1 (sha256 e72900e8681c51d1f235f2337f14330c22de2e6859302b55247172fb9132bd97), port 40257 (later boot 43193 after screen-off cold start).

## Pre-flight fixes required by API 37 (were silent on API 31)
1. MainActivity.kt:361 registerReceiver(listenReceiver, IntentFilter(ACTION_LISTEN)) -> SecurityException on API 33+ ("One of RECEIVER_EXPORTED or RECEIVER_NOT_EXPORTED should be specified..."). Fixed with Context.RECEIVER_NOT_EXPORTED (same-process internal broadcast, minimal privilege per D-3). Without it the Activity dies at onCreate on every launch.
2. t77 patch target: engine payload profile (files/engine-e72900e8681c51d1/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml), NOT the app dsh-home copy - the payload template already ships the full patch; appending to the app copy duplicates entries. baseURL http://127.0.0.1:8787 (adb reverse), models: - id: fake-deepseek (contextWindow 131072, maxTokens 8192).
3. Permissions re-granted post-flash: accessibility (settings put secure enabled_accessibility_services), notification listener (cmd notification allow_listener), READ_CONTACTS (pm grant).

## T77 rerun result (session-c4067d4b, 106 records, cursor=105)
14/14 device tool calls really executed:
| # | tool | result |
|---|------|--------|
| 1 | file_read | not_found README.md (expected) |
| 2 | file_list | ok: 1 entry t77-probe.txt |
| 3 | file_write | ok: wrote 27 bytes |
| 4 | screen_read | **REAL: 66 nodes, focused android.widget.FrameLayout (1440x3120)** |
| 5 | screen_tap | tap_timeout: gesture dispatch did not settle (same on API31, not a regression) |
| 6 | device_status | ok: HD1911/OnePlus build info |
| 7 | setting_get | ok: airplane_mode null |
| 8 | notification_list | ok: 5 notifications |
| 9 | notification_dismiss | not_found dummy key (expected) |
| 10 | notification_reply | not_found dummy key (expected) |
| 11 | app_list | ok: 105 apps |
| 12 | app_launch | ok: launched com.android.settings |
| 13 | contacts_search | query_failed pre-grant; ok after pm grant READ_CONTACTS |
| 14 | clipboard_get | clipboard_empty (expected) |
approval/asked 8 + decided 8 (auto-approval plugin active). Second run (session-34a99f90) confirms stability.

## T73 screen-off cold start (2026-12-26 20:41)
input keyevent KEYCODE_SLEEP -> mWakefulness=Dozing -> am force-stop -> am start -> engine boots (engine-stdout.log new entry, port 43193, HTTP 401 auth-gated = alive). backgroundStartDeferred WIP path verified: no ForegroundServiceStartNotAllowedException death, engine installed and listening while the screen was off.

## U-7 path A verified
curl GET /?token=<launch token> -> 303 See Other + Set-Cookie dsh-auth (HttpOnly, SameSite=Strict, 30d). Shell-layer token exchange works on API 37; t57's 401 was an old-build artifact.
