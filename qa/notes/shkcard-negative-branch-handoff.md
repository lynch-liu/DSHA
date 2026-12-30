# QA-T18c（SHK-CARD-001 真机负分支验证）交接

- 任务：t31（attempt e8d5c5f7-d11a-4f83-af39-cf583f8febba）
- 日期：2026-12-31 · 成员：framework-engineer
- 设备：真机 192.168.31.157:38479（OnePlus 7T Pro，adb shell uid=0 root，context=u:r:su:s0）

## 结论：负分支验证通过（核心交付）

SHK-CARD-001 在 Shizuku server 死亡期间真机实跑：**3/3 步 PASS，退出码 0**。
- 证据：`reports/t31-shkcard-negative/result.json`（s1/s2/s3 全 PASSED，断言全 true）+ `shots/shk-card-001-s3.png`（124488 字节）。
- 关键断言：`shizuku_not_ready_card_present=true`（「Shizuku 未就绪」卡片在诊断页可见）、`shell_channel=true`（卡片文案含「Shizuku·ADB」双通道提示）、`activity=com.dsh.shell/.SettingsActivity` 实际值与 expect 一致。
- 口径：server 侧（Shizuku）非本体系职责；本用例验证「server 未就绪 → 卡片如实呈现 + 双通道引导」，与 t20 真机就绪分支（卡片缺席）合看即双分支闭环。

## 驱动修复（emulator.mjs / real.mjs 共用逻辑）

1. `shell_channel` 正则扩为 `/双|[Dd]ual|Shizuku.*ADB|ADB.*Shizuku/i`——真机卡片文案实测为「Shizuku·ADB」，旧正则只匹配「双通道」会漏报。
2. CDP 挂起加固（emulator.mjs，4 处）：`Cdp.send` 加 10s 超时（超时 reject + `cdpBlocked` 标记）；`eval` 见「超时」不重试直接抛；`ensureCdp` 见 `cdpBlocked` 不再 attach；`allTexts()`/`guestUnlockIfNeeded()` 见 `cdpBlocked` 跳过 CDP 路径降级原生面。
   - 实测收益：applyAction 15.5s → evaluateAssert 2ms（`reports/_t31-direct.mjs` 计时），端到端 16s 跑完。
3. 真机轮（t20）已修的 3 处（清单路径锚定 / sha16 目录口径 / 冷启自适应等待）保持。

## Shizuku server 恢复尝试（环境侧，留给用户）

验证期间 server 已死（21:31 后无 rish 进程、/data/adb 为空）。恢复尝试与结论：
- `su` 二进制不存在；`adb shell` 本身是 root（uid 0 / su context），但 Shizuku root 模式需要 **root 管理器**（KSU/APatch/SukiSU 类）安装系统级组件——本机无 root 管理器，故「启动（针对已 root 设备）」UI 行 tap 无效。
- 从 base.apk assets 提取 rish 启动器（`assets/rish` + `assets/rish_shizuku.dex`）以 root 直起 `app_process ShizukuShellLoader`：logcat 显示 REQUEST_BINDER broadcast 已发，但 app 侧回「Binder not received or Shizuku service not running」→ System.exit(1)。adb 侧 root 直起被 binder 注册链路阻断。
- 用户此前（t16/t20）Shizuku 就绪走的是**无线调试配对**车道。恢复路径（用户操作二选一）：
  1. 开发者选项 → 无线调试 → 启用 → 用配对码 `adb pair 192.168.31.157:<port> <code>` 重新配对，然后在 Shizuku app 内「通过无线调试启动」；
  2. 或在装有 root 管理器的环境里点「启动（针对已 root 设备）」。
- 设备临时文件已清理（/data/local/tmp/shizuku*、/sdcard dump）。

## 验证记录

- `node --check engine/src/drivers/emulator.mjs` → SYNTAX-OK
- mock 回归（example-001，`engine/bin/qa.mjs run --device mock`）→ 4/4 PASS，退出码 0
- 真机负分支端到端（reports/_t31-run.mjs）→ 3/3 PASS，退出码 0
