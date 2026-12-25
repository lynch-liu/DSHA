# t71 长会话 ≥30min 峰值采集（真机 d25353bb / OnePlus 7T Pro / Android 12）

- 任务：t2 [device-prep] 第 2 项。长会话峰值采集（PSS / VmRSS / VmHWM 三档）。
- 口径（内存红线 A 已拍板）：功能优先，接受超线；治理建议基线 350–550MB。
- 采集工具：spike/tools/device-bench.ps1 -Mode Soak（Background 套件同源采集器：
  Take-MemorySample 按引擎树 PID 汇总 VmRSS/VmHWM，PSS 取自 dumpsys meminfo；
  每 run 目录写 summary.json + run-status.json + manifest.sha256）。
- 引擎进程口径：本构建 :engine 为进程内 libnode（无独立 ':engine' 进程），
  EngineService 与壳同进程（com.dsh.shell，pid 23701）——EngineProcess 传
  com.dsh.shell，采集器按引擎树 PID 汇总壳进程全部线程内存。
- 检查点：5 / 15 / 30 分钟（≥30min 长会话峰值）。场景 home（send HOME 后台驻留）。

## 证据清单

- summary.json / run-status.json / manifest.sha256：采集器结构化输出
- memory-*.txt：各检查点原始 ps / dumpsys meminfo 快照
- commands.log：完整命令序列

## 结果

采集 2026-12-25 19:47:42 → 20:17:53（1810.7s，exit 0，无 warning，integrity_failed=false）。
场景 home（后台驻留），检查点 5/15/30min，引擎进程 com.dsh.shell（pid 23701，
进程内 libnode 口径）。三档指标（dumpsys meminfo PSS / VmRSS / VmHWM）：

| 检查点 | PSS (dumpsys) | VmRSS | VmHWM | CPU（引擎树，单核%） | 存活 |
|--------|---------------|-------|-------|----------------------|------|
| 基线 19:47 | 367.5 MB (376317 kB) | 427.26 MB | 487.64 MB (499344 kB) | 4.98% | — |
| 5 min | 242.2 MB (248057 kB) | 376.03 MB | 487.64 MB | 4.48% | alive, same pid |
| 15 min | 232.7 MB (238276 kB) | 364.28 MB | 487.64 MB | 4.96% | alive, same pid |
| 30 min | 235.5 MB (241124 kB) | 366.48 MB | 366.48 MB | 4.00% | alive, same pid |

- 长会话 ≥30min 峰值：VmRSS 峰值 427.26 MB（基线），30min 时 366.48 MB；
  PSS 峰值 367.5 MB（基线），稳态 232–242 MB；VmHWM 全程峰值 487.64 MB。
- 对照内存红线 A（功能优先，接受超线；治理建议基线 350–550MB）：全部三档
  落在 350–550MB 带内（峰值 487.64MB < 550MB），无治理动作触发。
- 存活信号：三个检查点 engine_alive=True、same_root_pid_set=True
  （无引擎重启，PID 23701 全程未变）。
- 如实记录：30min 样本 VmHWM 读数（375276 kB）与 VmRSS 相等且低于前三个
  样本的 499344 kB——/proc/23701/status 原始文件（memory-04-...-proc-23701-status.txt）
  确为此值；进程上下文切换计数（voluntary 12267→12369）表明进程未重启，
  该下降为内核读数异常，如实记录不解释。峰值口径仍取全程最大值 487.64 MB。
