# 07 · 后台保活 — result

**状态：自动采样 PASS（5/15min 检查点存活）；OEM/弱网/熔断/常驻开关待人工或成品**

- 场景：HOME 切后台，检查点 5/15 分钟（实际等待 300.01s / 900.01s）。

| 检查点 | engine_alive | 同根 PID | RSS (MB) |
|---|---|---|---|
| 5 min | True | True（5481） | 74.29 |
| 15 min | True | True（5481） | 79.55 |

- 脚本口径：`survived_without_root_pid_change=true` 仅表示采样时根 PID 仍在且同 starttime，不证明 UI 可恢复或系统未冻结；回前台交互/页面可用性需人工截图补证（NOT RUN）。
- 未覆盖（T5/真机独占）：空闲 5min±30s 停服、常驻开关 6h 白名单机型、杀进程退避 1/2/4s、10min 3 次熔断、后台 30min、拔网/弱网、小米/华为/OPPO/vivo/三星 OEM 白名单与自启策略（本机为 OnePlus/氧 OS，按 RUNBOOK 468–638 人工另测）。

**证据**：`20261223T131900Z/`（background/send-home.txt、background/checkpoint-5min-* 与 checkpoint-15min-*、memory/NN-background-*min-UTC-*.txt、summary.json 的 background.checkpoints、manifest.sha256）。
