# 05 · 延迟 — result

**状态：原值登记（不判 T1/T2/T3 KPI）**

- 3 冷 + 1 暖 `am start -W`（Activity 启动代理，≠产品 TTI/首屏）：

| 轮 | Status | WaitTime (ms) | host roundtrip (ms) |
|---|---|---|---|
| cold-01 | ok | 226 | 305 |
| cold-02 | ok | 240 | 328 |
| cold-03 | ok | 214 | 297 |
| warm-01 | ok | 76 | 170 |

- 本 ROM（OnePlus API 31）`am start -W` 不回 `TotalTime` 行，只回 `WaitTime`；脚本已按此口径记录并 warning（device-bench.ps1 两处判定修正，commit 前由队长集成）。
- 判定边界：上述为启动代理值，**不能**填 T1（P50≤5s/P90≤9s）、T2（引擎冷启/WebUI 首屏）或 T3（S-2 <10s）；正式 KPI 需仪器化埋点，本轮 **NOT RUN**。样本 3 次仅冒烟，不足以估 P90。

**证据**：`20261223T131600Z/`（launch/*-am-start.txt、launch/*-activities.txt、screens/*.png、summary.json 的 launch 数组）。
