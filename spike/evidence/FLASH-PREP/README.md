# 刷机前设备环境快照（FLASH-PREP）

采集时间：2026-12-26 08:27 (Asia/Shanghai)。设备：OnePlus HD1913 (OnePlus7TPro)，
adb serial d25353bb，ColorOS Android 12 (SDK31)，fingerprint
OnePlus/OnePlus7TPro/OnePlus7TPro:12/SKQ1.211113.001/Q.202303230254:user/release-keys，
security_patch 2022-12-05，display.id HD1913_11_F.22。用户将刷 LineageOS 24 (Android 17)，数据清空——本目录是刷机前的环境基线。

## 文件清单

| 文件 | 内容 |
|---|---|
| getprop.txt | getprop 全量（1109 条属性） |
| pm-list-packages-3.txt | pm list packages -3（30 个第三方包） |
| dumpsys-package-com.dsh.shell.txt | com.dsh.shell 完整 dumpsys（requested/install/runtime 权限、codePath、User 0 状态） |
| dumpsys-appops-full.txt | dumpsys appops 全量（uid 10302 无任何条目 = 全部默认） |
| appops-key-ops.txt | 关键 appops 逐项查询（SYSTEM_ALERT_WINDOW=default、READ/WRITE_CLIPBOARD=allow 等） |
| accessibility-services.txt | enabled_accessibility_services / accessibility_enabled / 通知监听清单 / 放大键/触觉反馈等 |
| notification-listeners.txt | dumpsys notification 通知流快照 |
| clipboard-dumpsys.txt | dumpsys clipboard（当前为空） |
| contacts-availability.txt | 联系人 provider 探测（shell uid 无 READ_CONTACTS 查不到；app 侧已授权） |
| services-list.txt | service list（clipboard 等服务注册确认） |
| battery-optimization-whitelist.txt | dumpsys deviceidle whitelist（com.dsh.shell 在白名单） |
| dsh-home.tar | files/dsh-home 全量 tar（会话/config/credentials，1.5 MB） |
| engine-files.tar | 当前引擎目录 files/+bin/+checks 子树（profile 模板层，600 KB） |
| engine-manifest.txt | 当前引擎目录清单（16617 文件、15 个 engine-* 目录、current 指针） |
| adb-backup-probe.txt | adb backup 可行性探测（0 字节，需设备确认 + manifest allowBackup=false） |

## 关键环境事实（刷机后需重建）

### 权限与授权（ColorOS 实测授予态）
- install 权限（自动授予）：INTERNET / ACCESS_NETWORK_STATE / FOREGROUND_SERVICE /
  ACCESS_NOTIFICATION_POLICY / REQUEST_IGNORE_BATTERY_OPTIMIZATIONS 全部 granted=true
- runtime 权限（用户授予，USER_SET）：ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION /
  ACCESS_BACKGROUND_LOCATION / BLUETOOTH_SCAN / BLUETOOTH_CONNECT / READ_CONTACTS 全部 granted=true
- POST_NOTIFICATIONS / WRITE_SETTINGS：未授予（app 运行时按需申请）
- 无障碍服务（用户手动授权，刷机后必须重做）：
  enabled_accessibility_services = com.dsh.shell/com.dsh.shell.DshAccessibilityService，accessibility_enabled=1
- 通知监听（用户手动授权）：enabled_notification_listeners 含
  com.dsh.shell/com.dsh.shell.DshNotificationListener（与 gearhead/oplusnotificationmanager/gms/launcher 并列）
- appops：uid 10302 零条目，全部默认（SYSTEM_ALERT_WINDOW=default；READ/WRITE_CLIPBOARD=allow）
- 电池优化豁免：com.dsh.shell 在 deviceidle whitelist（user,com.dsh.shell,10302）

### 剪贴板 / 联系人可用性
- clipboard 服务已注册（service list 含 clipboard）；当前剪贴板为空
- contacts provider 存在；shell uid 查询被拒（无 READ_CONTACTS），app 侧 READ_CONTACTS 已授予

### 引擎侧数据（app sandbox /data/user/0/com.dsh.shell/）
- files/ 下 15 个 engine-* 目录（历史版本）+ engine-current 指针（当前 3030474175ca8caf，429 MB，16617 文件）
- files/dsh-home（DSH_HOME，2.1 MB）：profiles/dsh-mobile/cordis.patch.yml（含 t77 fake-llm 路由 +
  auto-approval + agent-default-model 追加段）、.credentials.yaml（DEEPSEEK_API_KEY）、
  sessions/（3 个会话目录）、storages/、tmp/
- 已 pull：dsh-home.tar（全量）、engine-files.tar（files/bin/checks 子树）
- 429 MB 引擎载荷本体（node_modules/libnode.so）未 pull——可由 APK 重建（build.ps1 -Arm64Only -CompletePayload），非用户数据

### adb backup 可行性：不可行
- 探测：adb backup -f adb-backup-probe.ab com.dsh.shell → 挂起等待设备确认（20s 超时，0 字节）
- 且 AndroidManifest.xml allowBackup="false" → 即使确认也不产出数据
- 替代：tar 经 /data/local/tmp 中转 pull（本目录 dsh-home.tar / engine-files.tar 已验证可行）

### AVD / 端口 / token
- adb reverse：tcp:8787 tcp:8787（fake-llm PC 127.0.0.1:8787 → 设备 localhost:8787）
- 引擎 HTTP 端口：每次 boot 动态分配（上次 37533），从 files/dsh-home/engine-stdout.log 的
  http://127.0.0.1:<port> 取
- host-authentication token：每次 boot 重新生成（上次 9QHBYFK3X1PHpJPLeVLZ2Qs2ZXlnqEPyJrQcHplMkxs），
  从 engine-stdout.log 的 token= 取
- PC 侧 fake-llm：node repo/spike/tools/t77-smoke/fake-llm.js 8787 fake-llm.log（当前已在跑，PID 24124）

## 刷机后需重做步骤清单（LineageOS 24 / Android 17）

1. 刷机 + 解锁 bootloader 后：开发者选项 + USB 调试授权，adb devices 认到设备
2. adb reverse --list 无 → 重设：adb -s <serial> reverse tcp:8787 tcp:8787
3. PC 侧起 fake-llm（若冒烟需要）：node repo/spike/tools/t77-smoke/fake-llm.js 8787 fake-llm.log
4. 构建 APK：powershell -File repo/android/build.ps1 -Arm64Only -CompletePayload
   （产物 repo/android/build/shell.apk；注意 Android 17 = SDK 37，build.ps1 已按 targetSdk 36/minSdk 31 构建）
5. adb install -r shell.apk
6. 授权顺序（ColorOS/LineageOS 差异注意）：
   a. 通知使用权（通知监听）：设置 → 通知 → 拒绝打扰/通知使用权 → 勾选 com.dsh.shell
   b. 无障碍服务：设置 → 无障碍 → 已安装的服务 → com.dsh.shell DshAccessibilityService 启用
      （screen_read/screen_tap 真执行前置；ColorOS 需手动，settings put secure 在新系统上同样大概率被拒）
   c. 运行时权限弹窗：定位（精/粗/后台）、蓝牙扫描/连接、联系人（READ_CONTACTS）
   d. 电池优化豁免：adb shell dumpsys deviceidle whitelist + com.dsh.shell（或设置里手动）
7. 启动 app：adb shell am start -n com.dsh.shell/.MainActivity 等引擎 boot
   （engine-stdout.log 出现 [android-device] device tools: 14 registered）
8. 设备侧 spike 补丁（仅冒烟用，不落仓）：
   - node_modules/@deepseek-ai/node-addon-system/lib/flock.js ← spike/tools/t77-smoke/flock-patch.js（android no-op）
   - node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js ← spike/tools/t77-smoke/installed-persistence.js（rename fallback）
   - node_modules/@dsh-android/plugin-auto-approval ← spike/tools/t77-smoke/auto-approval.js + package.json（allowed-once answerer）
   - cordis.patch.yml（引擎目录 files/dsh-home/profiles/dsh-mobile/ 与 app 级 files/dsh-home/profiles/dsh-mobile/ 两处）
     追加：llm-deepseek patch（baseURL http://127.0.0.1:8787 + fake-deepseek 模型）、
     auto-approval insert、agent-default-model patch（provider deepseek-official model fake-deepseek）
   - .credentials.yaml 追加 refs: DEEPSEEK_API_KEY: sk-fake-t77-local
   - 重启 app 使补丁生效
9. 冒烟复跑：flow12.sh（spike/evidence/T77-CAPABILITY/flow12.sh 口径）经 run-as com.dsh.shell 执行
10. 数据恢复：dsh-home.tar 解包回 files/dsh-home（会话/配置/凭据）；引擎载荷由 APK 重建
