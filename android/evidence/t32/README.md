# t32 证据索引：CapabilityHub 接线 / permission-presets pending / T110+T111

## ① CapabilityHub 接线（EngineService ↔ plugin-device）

- 接线实况（无需改动，HEAD 637cbe8 起已存在）：
  `repo/android/src/com/dsh/shell/EngineService.kt:82-83` —
  `bridgePair = socketpair()` → `EngineNative.startEngine(..., engineFd = bridgePair[1].fd, ...)`
  → `CapabilityHub.start(appFd = bridgePair[0].fd)` → `ControlChannel.start(ctrlRead)`。
- 注册冒烟（host 侧，node v22.16.0）：
  - `repo/android/build/t32-capability-smoke.mjs` → **8 PASS / 0 FAIL**，exit=0：
    真实 `@deepseek-ai/plugin-device` apply() 直传 Duplex，capability/list 上 wire，
    14 工具注册（`device tools: 14 registered (14 new)`），androidBridge 服务提供，
    风险四档 pre-execute：read→allow；write/sensitive/dangerous→ask。
  - `repo/android/build/t32-capability-diff.ps1` → **14/14 描述符与 manifest 逐字段一致**，exit=0：
    file_read/file_list/file_write/screen_read/screen_tap/device_status/setting_get/
    notification_list/notification_dismiss/notification_reply/app_list/app_launch/
    contacts_search/clipboard_get（group/risk/needsUnlock/timeoutMs 全对）。

## ② permission-presets 等服务型条目（pending 根因登记）

详见 `payload-missing.md`：
- spill-local：**已激活**（t29 源码补丁：os.tmpdir 不看 TMPDIR → try/catch 回落 cwd/spill-tmp）。
- permission-presets：**结构性 pending**，根因三连：
  1) 组合树内没有任何 ShellExecutor（bash-local/pwsh-local 不在树内）；
  2) 设备 /system/bin 无 bash（实测仅有 sh/toybox）；
  3) permission-presets 激活校验要求带沙箱模式的 executor，Android 无 Landlock/bwrap。
  设备日志实锤：`permission (@deepseek-ai/dsh-permission-presets): pending (waiting for service: shell)`。
- 闭包上限缺失件：@deepseek-ai/dsh-host-apiproxy、sherpa-onnx（任何参考源均无）。
- 组合机制约束：cordis 补丁只能覆盖既有顶层行 / 向既有 group insert，无法新增顶层插件行。

## ③ T110 连接失败文案 + T111 entryUrl 退避

`repo/android/src/com/dsh/shell/MainActivity.kt`（视图代码构建，无 res/layout）：
- listen 超时 45s → `startAttempts++` → 退避 2s/4s/8s/16s（上限 30s）重启 EngineService，
  最多 5 次；中间态文案 `engine not responding — retry in Ns (attempt x/5)`（橙）；
- 5 次仍无 listen → 终态 `DSH engine unavailable — tap screen to retry`（红），
  engineStartArmed=false 允许点按重新武装；
- ensure() 失败沿用 `engine produced no entryUrl`。

设备验证（d25353bb，shell-t32.apk 213,144,633 B，payload sha256 5ef433c6…）：
- 正常路径：冷启动（屏幕解锁态）→ `EngineService: engine listening http://127.0.0.1:39725` →
  `ShellActivity: engine listening: http://…`（t32-boot.log）。permission-presets pending 实锤同日志。
- 失败路径调试中发现并修复的真实缺陷：屏幕锁定（keyguard）期间 monkey 启动时 Activity 后台化，
  `onResume → startService(EngineService)` 被 Android 12+ 拒绝 →
  `BackgroundServiceStartNotAllowedException` FATAL 崩溃（t32-failpath-full.log 实锤：
  `FATAL EXCEPTION: main … Unable to resume activity … app is in background uid
  UidRecord{… idle change:idle|cached procs:0}`）。修复：startEngineService try/catch 捕获
  后台启动拒绝（记 deferred 日志不崩），onWindowFocusChanged 焦点回归时重新武装。
- 失败路径（静默存活引擎：有效 JS 但永不发 listen，node 存活 → 服务与 Activity 均存活）：
  45s 超时退避日志序列完整（t32-failpath-ui.log）：
  `no entryUrl in 45000ms; retry 1/5 in 2000ms` → `2/5 in 4000ms` → `3/5 in 8000ms`
  → `4/5 in 16000ms` → `engine never listened after 5 attempts`。
  UI 文案双态实采（uiautomator dump，t32-ui60.xml / t32-final.xml）：
  退避中 `engine not responding — retry in 2s (attempt 1/5)`；
  终态 `DSH engine unavailable — tap screen to retry`（T110 连接失败文案）。
  引擎已恢复（payload-staging/bin/dsh.mjs 原样回装，md5 校验一致）。
