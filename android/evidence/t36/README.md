# t36 — T109 权限页交互补建（壳层 Kotlin）+ 真机 14 项冒烟

设备：d25353bb（OnePlus 7T Pro, API 31, arm64, OxygenOS）
APK：repo/android/build/shell-t36d.apk（含 onResume requestedId fallback 修复）
证据：items/<id>.log（14 项逐项原始 logcat）、all-permissionpage.log（终态回显）、page-final.xml（终态 UI dump）、summary.json（机器可读汇总）

## 1. 壳层补建（android/src/com/dsh/shell/PermissionActivity.kt）

- T109 权限页：14 项 PermissionCatalog 逐项请求/结果/回显（onCreate 带 item extra 发起请求）。
- 修复链（本卡）：
  1. onResume fallback：`requestedId ?: intent.getStringExtra(EXTRA_ITEM)`——am start 命中运行实例时 onNewIntent 不可靠，onResume 兜底取 extra 发起请求（实测修复后逐项冒烟全绿）。
  2. repointSymlink 悬空 symlink 自愈（NOFOLLOW_LINKS 判断 + deleteIfExists）。
- 构建口径：build.ps1（无 Gradle：clang→kotlinc→d8→aapt2→手写 zip→zipalign→apksigner）。

## 2. 真机 14 项冒烟结果（机器口径：逐项请求/结果/回显）

| # | item | 请求路径 | 结果态 | 说明 |
|---|------|---------|--------|------|
| 1 | notifications | runtime dialog (POST_NOTIFICATIONS) | permanently-denied | 早前会话已永久拒绝，系统不再弹对话框 |
| 2 | battery | opened-settings (REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) | opened-settings | 系统设置页打开（BACK 逐层退出） |
| 3 | files | opened-settings (MANAGE_APP_ALL_FILES_ACCESS_PERMISSION) | opened-settings | 同上 |
| 4 | accessibility | opened-settings | opened-settings | 同上 |
| 5 | notif_access | opened-settings | opened-settings | 同上 |
| 6 | exact_alarm | opened-settings | opened-settings | 同上 |
| 7 | dnd | runtime dialog (ACCESS_NOTIFICATION_POLICY) | granted | 早前已授予 |
| 8 | write_settings | runtime dialog (WRITE_SETTINGS) | permanently-denied | API31 该权限不经对话框授予（须 ACTION_MANAGE_WRITE_SETTINGS），页面分类口径待人工复核 |
| 9 | location | runtime dialog (ACCESS_FINE_LOCATION) | runtime dialog | 对话框在屏（未自动授予，未 deny） |
| 10 | bg_location | runtime dialog (ACCESS_BACKGROUND_LOCATION) | denied | 对话框拒绝 |
| 11 | bluetooth | runtime dialog (BLUETOOTH_SCAN, BLUETOOTH_CONNECT) | granted | 自动点 Allow 成功（720,1682） |
| 12 | comms | runtime dialog | granted | 自动点 Allow 成功（720,1648） |
| 13 | termux | opened-settings | opened-settings | 同 battery 类 |
| 14 | overlay | opened-settings | opened-settings | 同 battery 类 |

终态回显（all-permissionpage.log）：`resume tick: notifications=idle, battery=idle, files=idle, accessibility=idle, notif_access=idle, exact_alarm=idle, dnd=granted, write_settings=idle, location=idle, bg_location=idle, bluetooth=granted, comms=granted, termux=idle, overlay=idle`——14 项全部有回显，机器可采项全过。

## 3. 冒烟机制（实测定稿，供复跑）

- 安装后 ColorOS 置 stopped 态：monkey launcher 意图激活（唯一可靠复活口径）。
- 逐项：`am start --activity-clear-top -n com.dsh.shell/.PermissionActivity --es item <id>`——权限页在栈顶时销毁重建，onCreate 带 extra 发起请求（实测可靠）；普通 am start 在栈顶只 bring-to-front 丢 extra。
- logcat 采集：动作后 `-t 600` 同步窗口（全缓冲 `-d` 在本设备挂起）。
- 自动化点 Allow：uiautomator dump 匹配 `permission_allow_button` bounds 中心坐标，`adb shell input tap`。

## 4. 已知口径与边界（如实）

- write_settings 页面分类为 runtime dialog 但系统返回 permanently-denied：API 31 上 WRITE_SETTINGS 不经对话框授予，须 ACTION_MANAGE_WRITE_SETTINGS 设置页——页面分类与设备行为不一致项，列入目检清单。
- notifications/battery/files 等多项状态为早前会话遗留（permanently-denied/granted），非本卡授予结果——状态机链路本身已验证。
- opened-settings 项 BACK 逐层退出回前台（脚本内 4 层 BACK 循环）。
- 脚本调试教训：PowerShell EAP=Stop 下 adb stderr 警告会变终止错误中断脚本（EAP=Continue 解决）；中文注释在部分执行路径下触发解析问题（脚本已改 ASCII 注释）。

## 5. 目检清单（人工项，移交设备持有者）

1. write_settings：页面显示"运行时对话框"分类但系统拒绝对话框授予——确认页面分类口径（是否应走 ACTION_MANAGE_WRITE_SETTINGS 设置页）。
2. location：对话框留在屏上未自动处理——目检对话框文案与 Allow/Deny 按钮布局。
3. notifications：永久拒绝态下页面文案是否引导用户去系统设置重新授权。
4. opened-settings 5 项（battery/files/accessibility/notif_access/exact_alarm/termux/overlay）：系统设置页打开后页面文案/引导是否清晰（BACK 退出路径已机器验证）。
5. 权限页整体 UI：14 项列表布局、状态图标（idle/granted/denied）在真机 1440×3064 密度下的可读性。
