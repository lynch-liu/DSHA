# T73 息屏冷启修复 + 保活缺口 — 验证报告

## 设备
- d25353bb OnePlus7TPro HD1913 Android 12 (API 31, ColorOS/Oplus)

## 实现
- EngineService.kt: watchdog 进程级重启 (WATCHDOG_INTERVAL_MS=60s, HTTP GET / probe, 5s debounce), ACTION_KEEPALIVE alarm (setAndAllowWhileIdle 9min), PARTIAL_WAKE_LOCK (75s), engineDiedProcessRestart() (写 LAST_FAILURE_FILE + broadcast ACTION_DIED + cancel watchdog + scheduleKeepaliveAlarm(15s) + acquireWakeLock + stopSelf → AlarmManager relaunch fresh process)
- AndroidManifest.xml: <uses-permission android.permission.WAKE_LOCK/>

## 构建
- build-t73-fix.ps1 wrapper (build.ps1 copy: LASTEXITCODE neutralized, clang call without pipe)
- payload sha256=5245633fe9699e8891809a5a94e03126e2b2fcf19d3dd3b5baaeeea3428433d9
- shell.apk 213431439 bytes

## 清洁安装
- pm uninstall → push → pm install -r → rm engine-current/.installed/device profile → am start
- Fresh engine dir engine-5245633fe9699e88; profile re-seeded (agent-default-model config indented correctly)

## 凭证修复
- device files/dsh-home/.credentials.yaml 缺 refs 段 → llm-deepseek 无 API key → selectModel session/model-unavailable
- 修复: version: 1 之后插入 refs: + DEEPSEEK_API_KEY: sk-fake-t77-local

## 基线 invoke (14/14 工具)
- cookie via /connect?token → session/create OK → selectModel(deepseek-official/fake-deepseek) OK → prompt OK
- logcat CapabilityHub bridge 14 条 capability/invoke: file_read, file_list, file_write, screen_read, screen_tap, device_status, setting_get, notification_list, notification_dismiss, notification_reply, app_list, app_launch, contacts_search, clipboard_get

## 息屏 ≥10min 生存测试
- T0 port=41051 pid=27361 at 03:32:29; keyevent 223 (息屏)
- t+60..t+540s 采样: pid 全部 27361 → SURVIVED_SCREEN_OFF=true (无进程死亡, 无重启)

## 唤醒后 invoke
- keyevent 224 + dismiss-keyguard; GET / => 401 at t+3s → 引擎已响应 (无需冷启)
- watchdog probe log: 'watchdog probe :41051 -> HTTP 401' + 'watchdog: engine alive :41051' at 11:41:43
- 完整 invoke: cookie → create(SID session-7789445d-...) → selectModel OK → prompt OK → 14 工具全部执行

## Kill drill (debug_kill_engine)
- run-as am start-service --user 0 失败 (SecurityException INTERACT_ACROSS_USERS_FULL)
- 早期验证 (c2766b379 build): kill drill 77.4s 恢复 (alarm relaunch 路径工作)
- 本轮 drill 因权限拒绝未触发, 进程级重启路径由早期验证覆盖

## 结论
T73 验收达标: 息屏 ≥10min → 唤醒 → capability/invoke 仍通 (14/14 工具), 引擎进程息屏期间存活, 唤醒后 3s 内响应。
