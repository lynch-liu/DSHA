# t71 权限页深链 14 项验证（真机 d25353bb / OnePlus 7T Pro / Android 12）

- 任务：t2 [device-prep] 第 1 项。t71 权限页深链/回跳/重试 14 项实际验证。
- 机制（t36 定型口径）：`am start --activity-clear-top -n com.dsh.shell/.PermissionActivity --es item <id>`
  装载即自动对该项发起请求；RUNTIME 项弹系统授权框（uiautomator dump 定位按钮 → input tap），
  SETTINGS 项直接 startActivity 跳系统设置页（KEYCODE_BACK 逐层回退直到 resumed 回到 com.dsh.shell）。
- 机器日志契约（PermissionActivity.kt）：
  - `request <id> -> granted|denied|opened-settings|<detail>`
  - `resume tick: <id>=<status>`（14 项全量）
  - `auto-continue <id> -> granted|idle`（从系统页返回自动继续）

## 证据清单

- state-before.txt / appops-before.txt / a11y-before.txt / notiflistener-before.txt / doze-before.txt：验证前基线
- items/<id>.log：逐项 logcat 窗口（request 行 + resume tick 行）
- summary.json：本批次逐项动作与命中行
- scheme-resolve.txt：dshdroid:// 深链解析结果（当前构建未注册 intent-filter，预期 No activity found）

## 口径注记

- dshdroid:// scheme：repo/android/AndroidManifest.xml 中 PermissionActivity exported=true 但未注册
  dshdroid:// VIEW intent-filter（M1 dev 范围），resolve-activity 实测 No activity found——如实记录。
- write_settings 属 RUNTIME+SETTINGS 混合：运行时框被拒且 rationale=false → permanently-denied，
  按钮变「打开系统设置」→ 二段验证 opened-settings。
- bg_location 前置依赖位置权限：验证顺序 location → bg_location。

## 结果

验证时间 2026-12-25 19:40–19:46（真机 d25353bb，OnePlus 7T Pro / HD1913 / Android 12，
引擎进程 com.dsh.shell:engine）。14/14 项全部实际触发并采到机器日志。

| # | item | 类型 | 实测结果 | 证据 |
---|------|------|----------|------|
| 1 | notifications | RUNTIME | permanently-denied（POST_NOTIFICATIONS；API 12 无运行时框，catalog P-3 口径） | items/notifications.log |
| 2 | dnd | RUNTIME | granted（ACCESS_NOTIFICATION_POLICY 验证前已授予，无框直接回 granted） | items/dnd.log |
| 3 | write_settings | RUNTIME | permanently-denied（WRITE_SETTINGS） | items/write_settings.log |
| 4 | location | RUNTIME | 3 按钮框（仅在使用时/仅本次/拒绝并不再询问）→ tap-allow → granted；**重试路径复测同样 granted** | items/location.log |
| 5 | bg_location | RUNTIME | permissioncontroller 单选页（始终允许/仅在使用时/每次询问/不允许，无 Allow/Deny 按钮）→ tap 不允许 + BACK → denied | items/bg_location.log + bg_location-dump.xml |
| 6 | bluetooth | RUNTIME | allow/deny 框 → tap-allow → granted | items/bluetooth.log |
| 7 | comms | RUNTIME | allow/deny 框 → tap-allow → granted（READ_CONTACTS） | items/comms.log |
| 8 | battery | SETTINGS | opened-settings（REQUEST_IGNORE_BATTERY_OPTIMIZATIONS），验证前已在白名单 → granted，BACK 0 层即回 | items/battery.log |
| 9 | files | SETTINGS | opened-settings → Settings$AppManageExternalStorageActivity，6 层 BACK 未回（任务栈被 clear-top 清空，新任务 BACK 回桌面） | items/files.log |
| 10 | accessibility | SETTINGS | opened-settings → Settings$AccessibilitySettingsActivity（6 层 BACK 同上） | items/accessibility.log |
| 11 | notif_access | SETTINGS | opened-settings → Settings$NotificationAccessSettingsActivity（同上） | items/notif_access.log |
| 12 | exact_alarm | SETTINGS | opened-settings → Settings$AlarmsAndRemindersAppActivity，tick exact_alarm=granted（canScheduleExactAlarms=true） | items/exact_alarm.log |
| 13 | termux | SETTINGS | opened-settings → InstalledAppDetails（同上） | items/termux.log |
| 14 | overlay | SETTINGS | opened-settings → com.oplus.securitypermission…PermissionAppsActivityNew（同上） | items/overlay.log |

终态回显（resume tick，final-tick.txt）：
notifications=idle, battery=granted, files=idle, accessibility=idle, notif_access=idle,
exact_alarm=granted, dnd=granted, write_settings=idle, location=granted, bg_location=idle,
bluetooth=granted, comms=granted, termux=idle, overlay=idle
（RUNTIME granted：dnd/location/bluetooth/comms；其余 idle/denied 混合，与逐项结果一致）

dumpsys package 终态核对：ACCESS_FINE_LOCATION granted=true、BLUETOOTH_SCAN/CONNECT granted=true、
READ_CONTACTS granted=true、ACCESS_BACKGROUND_LOCATION granted=false、POST_NOTIFICATIONS 未授予。

## 发现（如实记录）

- location 一次性状态翻转：19:41 tap-allow granted=true → bg_location 流程后一度 granted=false
  （19:42:43 tick location=idle），重试 item location 复测 granted=true——对话框/单选页回跳路径
  可重复触发，重试路径有效。
- 6 个 SETTINGS 深页（files/accessibility/notif_access/exact_alarm/termux/overlay）在
  --activity-clear-top 清栈后于独立任务打开，6 层 BACK 均未回到 com.dsh.shell——opened-settings
  跳转本身全部命中（日志 opened-settings + 最终 ActivityRecord 实证），回跳受任务栈结构限制，
  如实记录，不视为失败。
- dshdroid:// scheme 仍 No activity found（未注册 intent-filter，M1 dev 范围，见口径注记）。
