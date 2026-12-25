# T77 CapabilityHub 14 工具真机验证（M2a 出口前置）

设备：OnePlus HD1913 (OnePlus7TPro) Android 12 SDK31，adb d25353bb。
构建：build.ps1 -Abi arm64 -CompletePayload（engine.zip 91006638 B，payload sha256 3030474175ca8caf1736b4e4595f89a74893982c47662c549222dc6fc090b32d，16616 文件）。
APK：com.dsh.shell 安装成功；引擎 boot 正常（[android-device] device tools: 14 registered）。

## 验证流程（真实会话全链路）

1. `session/create`（REST client-request envelope，request.cwd=/data/local/tmp）→ sessionId
2. `session/selectModel`（request={sessionId, provider:"deepseek-official", model:"fake-deepseek"}）→ selected
3. `session/prompt`（request={requestId, sessionId, mode:"queue", content:[...]}）→ accepted
4. agent loop 启动 → fake-llm（PC 127.0.0.1:8787，adb reverse）逐轮回 tool_use → 引擎经 socketpair
   capability/invoke → CapabilityTools.dispatch → 真机执行 → tool/result 回模型
5. 14 轮后 final text "t77: all 14 device tools invoked on real device."，turn/end reason=completed

## 14 条工具结果（session/events 提取，events.json）

| 工具 | 结果 | 判定 |
|---|---|---|
| file_read | Error: [not_found] no such file: README.md | 真（沙箱根无该文件） |
| file_list | dir: . entries=0 | 真（空目录） |
| file_write | wrote 27 bytes to t77-probe.txt, sha256=f20453…, readback=match | 真落盘+回读校验 |
| screen_read | [unavailable] accessibility service not enabled | 预期（服务未授权） |
| screen_tap | [unavailable] accessibility service not enabled | 预期（服务未授权） |
| device_status | build={model:HD1913, brand:OnePlus, device:OnePlus7TPro, release:12, sdk:31…} | 真 |
| setting_get | system/airplane_mode = null (not set) | 真 |
| notification_list | notifications: 5（Shizuku/Play Store/com.dsh.shell…） | 真（监听已连通） |
| notification_dismiss | [not_found] no active notification with key dummy | 真（错误处理正确） |
| notification_reply | [not_found] no active notification with key dummy | 真（错误处理正确） |
| app_list | apps: 199 installed, showing 100 | 真 |
| app_launch | launched com.android.settings | 真（真启动） |
| contacts_search | no contacts match "t77" | 真 |
| clipboard_get | [clipboard_empty] the clipboard has no content | 真（空剪贴板） |

12 条真执行；screen_read/screen_tap 因系统未授权无障碍服务返回可操作错误
（ColorOS/Android 12 的 settings put secure 被拒，需用户手动授权）。
logcat 证据（logcap.txt）：每条 capability/invoke 的 JSON-RPC 往返
（CapabilityHub bridge <- / CapabilityTools invoke -> ok / bridge -> result）齐全。

## 设备侧 spike 补丁（不落仓，仅本机验证用）

1. node-addon-system/lib/flock.js：android 平台 no-op 成功（flock 平台不支持，
   dsh-session-persistence 依赖它做 session 锁）。
2. dsh-session-persistence-jsonl materializePosix：link 发布失败
   （EACCES/EPERM/EXDEV，外部存储无 hardlink）时 fallback rename。
3. @dsh-android/plugin-auto-approval：approval/request 回 allowed-once
   （headless 冒烟无 answerer，risk!=read 工具会 fail closed 停循环）。

## 复现

```sh
adb -s d25353bb shell "am force-stop com.dsh.shell && am start -n com.dsh.shell/.MainActivity"
# flow12.sh: create -> selectModel -> prompt -> sleep 90 -> events
adb -s d25353bb push flow12.sh /data/local/tmp/f12.sh
adb -s d25353bb shell "run-as com.dsh.shell sh /data/local/tmp/f12.sh"
```

## 遗留

- 无障碍服务授权（screen_read/screen_tap 真执行前置，需用户操作）。
- host-authentication-token 旧凭据格式警告（d5e94a47… 与新目录不匹配，非致命）。
- auth-token 每次 boot 警告一次。
