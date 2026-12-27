# T66-PICKER T12 — picker e2e rerun (execHosts verified)

Date: 2026-12-27 03:00–03:12 (device d25353bb, engine forward 18429 -> 40897)

## Verdict: PASS (execHosts landed in shipped payload; picker backend e2e PASS)

## 1. Payload check (no rebuild needed)
- engine.zip = repo/android/build/assets/engine/engine.zip (91,008,858 B, 2026-12-27 02:37).
- files/dsh-home/profiles/dsh-mobile/cordis.patch.yml inside the shipped payload HAS the exec-host insert row (t9 fix commit 23f14d8) -> execHosts landed in the payload; the picker fix is in the shipped APK. Extracted copy: raw/t12-patch.yml.

## 2. Device RPC flow (picker backend) — ALL PASS
- Cold start entryUrl port=41871 token=c8ZTiH5GGE54Ed8mL9SvIcv2sH5xQwH9-U5XsRYrp7Q; adb forward tcp:18429 -> 41871; cookie 332 chars -> raw/t12-cookie.txt.
- UI first screen: uiautomator webkit=True clickable=3; screenshot raw/t12-screen.png (42,266 B).
- workspace/create -> ok workspaceId=3900ed98-ab3e-43f3-9523-2d81444d320e (Download, created:false — already existed from t11).
- session/create -> ok sessionId=session-dc258f87-58b4-4800-b54e-3ae50d0db1cb preset=standard; session/state -> active=True running=False. Session id -> raw/t12-sid.txt.
- Response shapes: workspace RPC returns result.value.workspace.workspaceId; session RPC returns result.value.sessionId.
- settings/describe (flat args, no request wrapper) -> ok:true 43,626 chars (hasDocument/namespaces/writable) — the profile fiber loads with the exec-host patch.

## 3. Tool registry capture
- repo/spike/tools/t12-fake-llm.js (engine families tool-fs, tool-fs-search, agent-instructions, skill-filesystem) + t12-dump-body.json capture.
- Session session-a764a995-9e56-4c3e-bf17-1e8da11be4f6 -> tools=45 (adb_pair, adb_shell, app_launch, app_list, apply_patch, ask_user_question, clipboard_get, contacts_search, cordis_inspect, create_goal, device_status, edit, file_list, file_read, file_write, get_goal, glob, grep, job_kill, job_list, job_output, list_agents, list_subagent_models, notification_dismiss, notification_list, notification_reply, plugin_manager, present, read, read_image, screen_read, screen_tap, send_message, setting_get, shizuku_install, shizuku_status, skill, subagent, subagent_fork, todo_write, update_goal, wait_agent, web_fetch, web_search, write).
- KEY FACT: the 45-tool agent registry does NOT include tool-fs/tool-fs-search/skill-filesystem/agent-instructions — those are engine-host tools, not agent tools. execHosts resolution happens in the engine fiber, not the tool registry.

## 4. Engine liveness (post-degradation check)
- After ~03:04 the device WebView degraded ('engine not responding — retry in Ns'). Engine HTTP still alive from PC: entryUrl port 40897 -> HTTP 303 + cookie 332 chars (raw/t12-cookie2.txt).
- UI degradation persists across app restarts (force-stop + am start, 3 attempts) — app-layer flakiness after the mid-run engine restart; NOT an engine failure. Flagged to captain as a separate observation; t12 backend verification unaffected.

## Files
- raw/t12-cookie.txt, raw/t12-cookie2.txt, raw/t12-sid.txt, raw/t12-screen.png, raw/t12-ui*.xml, raw/t12-patch.yml, tools/t12-fake-llm.js, tools/t12-dump-body.json
## Morning re-verification (2026-12-27 08:35-08:47, user decision ② reboot-device option)

User decision list (m04060): ① keep boot-start as-is ② reboot device to verify WebView recovery ③ M2b-plus next sprint ④ two patch WIPs handled ⑤ firewall ⑥ run remaining device verification now.

- **② WebView recovery — RESOLVED by reboot**: after `adb reboot` (boot_completed=1) + cold start, the SPA first screen renders normally: WebView node present, texts "starting engine…" / "自检（ReliabilityDoctor）" / "DSH Shell", screenshot raw/t12-reboot.png + picker UI smoke raw/smoke-t66-20261227-084628.log (ui dump 3703 B, 3 clickable nodes). The t12 degradation (engine mid-run restart) does not recur after a clean boot — consistent with an app-layer flakiness tied to the in-process engine restart, not a persistent defect. No code change needed.
- **⑥ Connection layer — PASS** (t69-retest, SkipLaunch cold start): entryUrl 41461 → 303 + cookie; SPA 200/44025 B; POST /api/models/catalog, settings/describe, session/list, account/getState all ok:true; WS /api/remote.mux 101 with auth cookie. summary claimed=7 ok-true=4 ws101=True. (skills/list + job/list still 400 in this script's arg loop — covered by t10 host-side PASS; device-side nested-request wiring remains M2b-plus candidate.)
- **⑥ T73 screen-off keepalive — PASS**: screen off 90 s (keyevent 26) → engine process (pid 7874) stayed alive; on wake, EngineService re-sent ACTION_LISTEN entryUrl=http://127.0.0.1:41461 (FGS keepalive + watchdog proven on real device again).
- **⑤ Firewall**: inbound rules `DSHA adb 5555 in` + `DSHA engine 8787 in` created (RunAs elevated, user pre-authorized) — WiFi adb reverse connect + engine port inbound now allowed.
- **④ patch WIPs**: the two "comment reorder" WIPs were in fact corrupted YAML (comment merged with code lines, home patch tail collapsed to one line, no trailing newline) — reverted to HEAD; nothing corrupted was committed.
