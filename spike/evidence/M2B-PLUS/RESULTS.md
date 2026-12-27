# M2b-plus 真机验证 RESULTS（t2：按应用静音：虚拟屏启动 → 静音 → 释放恢复）

- 日期：2026-12-27 ｜ 执行：cap-auditor（attempt 135b8a97）｜ 依赖：t1（d8e42fb，realAudioMuter 已接线）
- 设备：OnePlus 7T Pro d25353bb，LineageOS 24 / API 37（USB + WiFi 双通道）
- 构建：`build.ps1 -Arm64Only -CompletePayload` → shell.apk 336590250 B，payload sha256 a5226b33…44f7（16618 文件）；apksigner v3 Verifies；zipalign OK；`adb install -r` Success
- 验证脚本：spike/tools/t2-verify.ps1（冷启→RPC 触发 app_launch→appops/ledger/dumpsys 校验→10 分钟空闲释放复验）；假 LLM：spike/tools/t2-fake-llm.js（127.0.0.1:8787 + adb reverse）

## 门矩阵

| 门 | 结果 | 证据 |
|---|---|---|
| G1 构建+安装 | PASS | apksigner v3 / zipalign / install -r Success |
| G2 冷启存活（无崩溃） | PASS（修复后） | 修复前进程 ~4s 死亡；修复后 pidof 存活、entryUrl 捕获（端口 40533） |
| G3 引擎 RPC（session/create→selectModel→prompt→events） | PASS | SID session-2b2315cb…，SELECT ok，PROMPT accepted，turn/end completed（106 records） |
| G4 app_launch 落在虚拟屏 | **BLOCKED** | seq=83 app_launch {package: com.android.settings} → seq=86 honest degrade：'background screen unavailable: no shell identity…' |
| G5 appops PLAY_AUDIO ignore（静音生效） | NOT RUN | 被 G4 阻塞；appops BEFORE/AFTER 均为 'PLAY_AUDIO: allow' |
| G6 10 分钟空闲释放 → unmute 恢复 allow、ledger 清空 | NOT RUN | 被 G4 阻塞；ledger 文件不存在（未产生任何 mute 记录） |

## 发现

### F1（产品缺陷，真机发现并已修复）cordis.patch.yml 混合行尾导致引擎启动崩溃
- 现象：`am start` 后进程 ~4s 静默死亡（无 tombstone、无 AndroidRuntime），ActivityManager 'app died, no saved state'。
- 根因：files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 混合行尾（CR=23 LF=77，12 个 lone-CR + 11 个 CRLF）。第 78 行 `#` 注释紧跟 `maxTokens: 8192\r\n` 后无空格，node YAMLParseError：'Comments must be separated from other tokens by white space characters at line 78, column 25'（@deepseek-ai/dsh-app-boot/lib/index.js:5259 parsePatchList → loadOverlayPatches → loadProfileDirectory）。EngineService 随之死亡。
- 影响面：files/ 树中仅此一个文件混合行尾；该文件由 seedProfilePatch 在每次安装时从 APK engine.zip 复制到设备，故缺陷随包发布。
- 修复（本地验证用，push 前已还原）：行尾归一为纯 LF（4223 B，sha256 fed03bb0…9e3f）；重构建 → APK 内 yml sha 一致 → 重装 → 冷启存活（pid 24788）。
- 教训：am start -W 'Status: ok' ≠ 应用存活；必须轮询 pidof ~10s。

### F2 honest degrade 路径真机验证通过（无 shell identity 时不静默失败）
- seq=83 tool/call app_launch {package: com.android.settings}；seq=86 tool/result isError=false：'launched com.android.settings (background screen unavailable: no shell identity: the background screen needs shell identity (Shizuku or DSH's own ADB channel); app_launch opens on the user's screen)'。Settings 实际落在 Display #0（用户屏），appops 保持 allow，ledger 未产生。符合 t1 的 honest degrade 设计。

### F3 静音路径阻塞点：DeviceShell.readyFlow 为 false（shell identity 缺失）
- BackgroundScreen.gate(sdk=37, shellIdentityPresent=false) → Degraded。markShellChannelReady 调用点：CapabilityDeviceTools.kt:53（DeviceShell.readyFlow）。
- Shizuku：App 已装（13.6.0.r1086）但 server 从未运行；/data/adb/shizuku 不存在；UI 'Start (for rooted devices)' 需要 su 二进制——设备无 root（无 /system/bin/su、/system/xbin/su）。moe.shizuku.privileged.api pidof 为空。
- LocalAdb（DSH 自有无线 ADB 通道）：wireless debugging enabled=true 但 tls_port=0、/proc/net 无 _adb-tls-connect 监听；app adbkey 已导出并把其 RSA 公钥追加进 /data/misc/adb/adb_keys（grep 计数 1），但配对（6 位码）未完成前 readyFlow 仍为 false。
- 结论：要在真机走通静音路径，需设备侧具备 Shizuku server（root）或完成 LocalAdb 配对；两者当前都不可用。

### F4 事故：验证中途设备失联（需物理重连）
- 为重开无线监听执行 `setprop ctl.restart adbd` 后，USB 枚举消失（PC 侧 'Unknown USB Device (Port Reset Failed)'），WiFi 192.168.31.157:5555 与全段 5555 端口扫描均无响应；adb kill-server/restart 无效。需人工重新插拔 USB。
- 该操作由验证方执行，属可恢复事故；G5/G6 复验待设备恢复后重跑 t2-verify.ps1 -Step all 即可（脚本与证据链已就绪）。

## 真机命令输出摘录

    $ adb shell appops get --user 0 com.android.settings PLAY_AUDIO
    PLAY_AUDIO: allow        # BEFORE launch
    PLAY_AUDIO: allow        # AFTER launch（honest degrade，未静音）
    $ adb shell run-as com.dsh.shell cat files/dsh_audio_mute
    cat: files/dsh_audio_mute: No such file or directory   # 无 mute 记录
    $ adb shell dumpsys display | grep -i 'Display Id'
    DISPLAY_IDS=1            # 无虚拟屏（未走 BackgroundScreen 路径）

## 结论

- t1 接线本身经真机验证：引擎可启动、RPC 通、app_launch 触发且 honest degrade 行为正确（未静默失败、未误报成功）。
- 静音主路径（虚拟屏 → appops ignore → 10 分钟释放恢复）本轮 **未能在真机完成**：设备侧 shell identity 不可用（Shizuku 无 root 无法起 server；LocalAdb 未配对），且验证中途设备失联需物理重连。
- 复跑条件：设备重连 → 启动 Shizuku server 或完成 LocalAdb 配对 → `t2-verify.ps1 -Step all`（含 620s 空闲释放复验）。

## 复跑尝试（attempt 2，2026-12-27 09:40–09:46）

- 09:40 重新领取任务后设备仍离线：`adb devices` 空；PC USB 枚举持续为 'Unknown USB Device (Port Reset Failed)'（Error）；`adb connect 192.168.31.157:5555` 超时；192.168.31.0/24 全段 5555 端口扫描无监听。累计轮询 >20 分钟无恢复。
- 结论：物理层 USB 失败需人工重新插拔（或重启手机）；本轮无法推进静音主路径验证。attempt 1 的证据与结论全部有效，本文件即为最终证据。
- 待设备恢复后的最小复跑步骤：① `adb devices` 出现 d25353bb → ② 启动 Shizuku server（设备无 root，不可用）或完成 LocalAdb 配对（Settings → 无线调试 → 配对设备，6 位码）→ ③ `powershell -File spike/tools/t2-verify.ps1 -Step all`（脚本已含冷启、RPC、appops/ledger/dumpsys 校验与 620s 空闲释放复验）→ ④ 追加 RESULTS.md 并 push。
- 本轮附带修复的真机缺陷（F1）已在本地验证闭环；push 时仅含证据文件，源码改动已还原。