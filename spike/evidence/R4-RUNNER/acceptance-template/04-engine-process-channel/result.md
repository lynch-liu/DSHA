# 04 · 引擎进程、端口、fd 与控制通道 — result

**状态：自动原始已采；进程存活 PASS；端口/fd/桥/握手待人工或成品**

- 进程：`pidof com.dsh.t103` → PID 5481，uid `u0_a293`（应用域，非 shell 域）；单进程应用（无 `:engine` 子进程/服务，`dumpsys activity services` = nothing）——t103 为 native1 测试壳，引擎与应用同进程，**引擎进程口径按实际进程名 com.dsh.t103 记录**。
- fd：`run-as com.dsh.t103` 可列出 /proc/5481/fd（应用 debuggable），原始已落盘；fd 计数趋势需冷启/稳态/后台/工具调用多时点采样（阈值 PRD 无具体数字，只报趋势）。
- 端口：`ss -ltn` 系统级监听原始已采；应用进程内回环 webserver 端口/token 需成品或可调试入口确认（本壳未暴露控制通道证据）→ 端口协商/非 0/回环限定 **NOT RUN**。
- 控制桥往返 P50≤15ms（T2）、握手超时 30s（T5）注入、socketpair 不暴露网络：**NOT RUN**（脚本不测，需 instrumentation/壳日志）。
- 16 KB 页加载（RD-12）：本机 PAGESIZE=4096 → **N/A（不适用）**；16 KB 真机加载仍需 16 KB 页设备回答。

**证据**：`20261223T131700Z/`（04-pidof.txt、04-process-tree.txt、04-services.txt、04-listening.txt、04-app-tcp.txt、04-fd-01.txt）。
