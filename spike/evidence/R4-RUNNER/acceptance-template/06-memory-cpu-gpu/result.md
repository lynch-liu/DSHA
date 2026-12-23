# 06 · 内存/CPU — result

**状态：原值登记，预算内（不判 KPI；真实会话负载 NOT RUN）**

三档 RSS（engine 根进程 com.dsh.t103 PID 5481，/proc/PID/status VmRSS，MiB）：

| 档 | 时点 | RSS (MB) | VmHWM 合计 (MB) | PSS (MB) | CPU |
|---|---|---|---|---|---|
| ① 冷启返回 | cold-am-return | 108.07 | 108.09 | 17.28 | — |
| ① settled | +5s | 105.78 | 110.83 | — | ≈0% |
| ② 空闲 10min | 实际等待 600.003 s | 106.13 | 110.83 | — | ≈0%（单核口径） |

- 阈值对照：S-6 冷启 RSS ≤350MB → **远低于**；PRD 全状态峰值 ≤1.2GB、堆 ≤768MB 未触（本壳无 pnpm 子进程，单进程口径）；§1.1 候选稳态 ≤300MB 亦满足——该预算无正式出处，只报原值不判过。
- 口径：仅引擎根进程（无后代）；VmHWM 合计为加性上界；PSS 取 dumpsys meminfo TOTAL；CPU 为 /proc/<pid>/stat 2s 差、仅存活进程，非整机。
- 线程数 15（冷启时点）。

**证据**：`../03-memory/20261223T131700Z/`（memory/*-pidof.txt、*-ps.txt、*-proc-5481-status.txt、*-pid-5481-meminfo.txt、summary.json 的 memory_samples、manifest.sha256）。
