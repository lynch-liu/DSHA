# 息屏 ≥10min 验证（真机 d25353bb）

## 目标

息屏 ≥10min → 唤醒 → capability/invoke 仍通（或冷启自恢复 ≤N 秒，阈值由探针定）。

## 流程

1. 复装我方最终 APK（c2766b37 payload），rm engine-current，force-stop + am start → 确认 listen 端口与 14 工具注册。
2. 设备侧 nohup 脚本（10min 息屏后唤醒）：
   input keyevent 223; sleep 640; input keyevent 224; cmd lock_settings dismiss; input swipe 540 1600 540 400; input keyevent 82
3. PC 侧轮询 dumpsys power mWakefulness=Awake → 唤醒后取新端口 → 走 verify-baseline-invoke.md 的 invoke 流程（session/create → selectModel → prompt → events）。
4. 判定：唤醒后 invoke 全通 = PASS；若引擎死亡但 alarm 自恢复（新端口 ≤N s 出现且 invoke 通）= PASS；两者皆败 = FAIL。

## 首轮结果（污染）

- 2026-12-26 09:26 轮：AWAKE at 442s（USB 检查延迟）；唤醒后端口 42963 监听，但该轮跑在 device2 的 APK（engine dir 238bb8949f003a49）上，不作为 T73-FIX 证据。
- 2026-12-26 09:33 轮：AWAKE at 152s（疑 device2 活动唤醒）；同样污染。

## 状态

已请 captain 排序设备访问（msg fa9b1346-4fc4-46a7-9e4a-fc554d641a9f）：device2 的 T77 复跑结束后复测。本文件待补最终结果。
