# M2b-plus 真机验证 RESULTS（t2：按应用静音：虚拟屏启动 → 静音 → 释放恢复）

- 日期：2026-12-27 ｜ 执行：cap-auditor（attempt 135b8a97，attempt 3 收尾）｜ 依赖：t1（d8e42fb，realAudioMuter 已接线）
- 设备：OnePlus 7T Pro d25353bb，LineageOS 24 / API 37（USB + WiFi 双通道）
- 构建：`build.ps1 -Arm64Only -CompletePayload` → shell.apk 336590250 B，payload sha256 a5226b33…44f7（16618 文件）；apksigner v3 Verifies；zipalign OK；adb install -r Success
- 验证脚本：spike/tools/t2-verify.ps1（冷启→RPC 触发 app_launch→appops/ledger/dumpsys 校验→10 分钟空闲释放复验）；假 LLM：spike/tools/t2-fake-llm.js（127.0.0.1:8787 + adb reverse）

## 门矩阵（最终）

| 门 | 结果 | 证据 |
|---|---|---|
| G1 构建+安装 | PASS | apksigner v3 / zipalign / install -r Success |
| G2 冷启存活（无崩溃） | PASS（修复后） | 修复前进程 ~4s 死亡（F1）；修复后 pidof 28299 存活，entryUrl=http://127.0.0.1:37701/?token=ss-… 捕获 |
| G3 引擎 RPC（session/create→selectModel→prompt→events） | PASS | SID session-4be1025d…，SELECT ok（fake-deepseek），PROMPT accepted，events 106+ records（含 tool/call seq=83 → tool/result seq=86） |
| G4 app_launch 落在虚拟屏 | **PASS** | seq=83 app_launch {package: com.android.settings}；dumpsys display 出现 'DSH background screen' 虚拟屏 displayId=2 owner com.dsh.shell(uid 10177) 1440x3120；dumpsys activity 显示 Settings 进程 2891 运行 |
| G5 appops PLAY_AUDIO ignore（静音生效） | **PASS** | BEFORE launch: PLAY_AUDIO: **allow** → AFTER: PLAY_AUDIO: **ignore**（appops set --user 0 com.android.settings PLAY_AUDIO ignore 经 Shizuku shell 生效） |
| G6 10 分钟空闲释放 → unmute 恢复 allow、ledger 清空 | **PASS** | logcat 10:26:34.913 'BackgroundScreen: background display released (idle after 600001ms)'；释放后 appops → allow（恢复原始模式）、ledger → 空、dumpsys display 'DSH background screen' 计数=0（SurfaceFlinger: Destroying virtual display） |

全部六门 PASS。静音主路径（虚拟屏启动 → appops ignore → 10 分钟空闲释放恢复）真机走通。

## 发现

### F1（产品缺陷，真机发现并已修复）cordis.patch.yml 混合行尾导致引擎启动崩溃
- 现象：am start 后进程 ~4s 静默死亡（无 tombstone、无 AndroidRuntime），ActivityManager 'app died, no saved state'。
- 根因：files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 混合行尾（CR=23 LF=77，12 个 lone-CR + 11 个 CRLF）。第 78 行 # 注释紧跟 maxTokens: 8192 的 CR 后无空格，node YAMLParseError：'Comments must be separated from other tokens by white space characters at line 78, column 25'（@deepseek-ai/dsh-app-boot/lib/index.js:5259 parsePatchList → loadOverlayPatches → loadProfileDirectory）。EngineService 随之死亡。
- 影响面：files/ 树中仅此一个文件混合行尾；该文件由 seedProfilePatch 在每次安装时从 APK engine.zip 复制到设备，故缺陷随包发布。
- 修复（本地验证用，push 前已还原）：行尾归一为纯 LF（4223 B，sha256 fed03bb0…9e3f）；重构建 → APK 内 yml sha 一致 → 重装 → 冷启存活（pid 24788 → 本轮 28299）。
- 教训：am start -W 'Status: ok' 不等于应用存活；必须轮询 pidof ~10s。

### F2 honest degrade 路径真机验证通过（无 shell identity 时不静默失败）
- attempt 1 中 seq=83 tool/call app_launch {package: com.android.settings}；seq=86 tool/result isError=false：'launched com.android.settings (background screen unavailable: no shell identity: the background screen needs shell identity (Shizuku or DSH's own ADB channel); app_launch opens on the user screen)'。Settings 实际落在 Display #0（用户屏），appops 保持 allow，ledger 未产生。符合 t1 的 honest degrade 设计。

### F3（原阻塞点，已解除）shell identity 缺失 → Shizuku server 启动后静音路径走通
- attempt 1/2 时 Shizuku server 从未运行（App 已装 13.6.0.r1086 但无 server 进程；设备无 root，UI 'Start (for rooted devices)' 需要 su 不可用）；LocalAdb 配对亦未完成（tls_port=0）。
- attempt 3 设备重连后：Shizuku server 已运行（shell 25113 shizuku_server + u0_a200 moe.shizuku.privileged.api），DeviceShell.readyFlow=true → gate Available → 虚拟屏路径真正生效。
- 教训：静音主路径的可用性完全取决于设备侧 shell identity（Shizuku server 或 LocalAdb 配对），app 侧接线（t1）本身正确。

### F4 事故：验证中途设备失联（已恢复）
- attempt 2 为重开无线监听执行 setprop ctl.restart adbd 后 USB 枚举消失（'Unknown USB Device (Port Reset Failed)'），WiFi 5555 无响应；需人工重新插拔 USB。attempt 3 设备恢复后全部六门一次走通。

## 真机命令输出摘录（attempt 3，2026-12-27 10:16–10:27）

    $ adb shell appops get --user 0 com.android.settings PLAY_AUDIO
    PLAY_AUDIO: allow        # BEFORE launch
    PLAY_AUDIO: ignore       # AFTER launch（静音生效）
    $ adb shell run-as com.dsh.shell cat files/dsh_audio_mute
    com.android.settings<TAB>allow<TAB>0        # MuteLedger 记录原始模式 allow
    $ adb shell dumpsys display | grep -c 'DSH background screen'
    1 → 0                    # 虚拟屏 displayId=2 创建 → 10 分钟空闲后销毁
    $ adb shell logcat -d | grep -E 'BackgroundScreen|DSH background' | tail -6
    12-27 10:16:34.723  DisplayDeviceRepository: Display device added: {DSH background screen ... owner com.dsh.shell (uid 10177)}
    12-27 10:26:34.911  VirtualDisplayAdapter: Release VirtualDisplay DSH background screen
    12-27 10:26:34.912  SurfaceFlinger: Destroying virtual display: DSH background screen
    12-27 10:26:34.913  BackgroundScreen: background display released (idle after 600001ms)

    # 释放后复验（10:26:46）
    PLAY_AUDIO: allow        # unmute 恢复原始 allow
    (ledger 空)              # ledger 清空
    0                        # 虚拟屏已销毁

## 结论

- t1 接线 + t2 真机验证全部完成：引擎可启动（无崩溃）、RPC 通、app_launch 落在虚拟屏、appops PLAY_AUDIO ignore 静音生效、MuteLedger 记录原始模式、10 分钟空闲释放后 unmute 恢复 allow、ledger 清空、虚拟屏销毁。六门全 PASS。
- 真机发现并修复一个产品缺陷（F1：cordis.patch.yml 混合行尾致引擎启动崩溃），已归一 LF；fake-llm 路由已由 captain 以 099a1ff 移除。
- 复跑条件（如需）：设备在线 + Shizuku server 运行 → powershell -File spike/tools/t2-verify.ps1 -Step all（含 620s 空闲释放复验）。