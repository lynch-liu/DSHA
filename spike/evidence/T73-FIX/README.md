# T73 息屏冷启修复 + 保活缺口（watchdog / RestartPolicy）

任务 t2（attempt 4a8b5621-b8a3-4e67-9334-d12a31091169）。前期探针结论见 ../T73-SCREENOFF/（10/10 轮：息屏→冷启→AMS 拒绝 FGS→唤醒后 ~4.5s 监听恢复，无进程死亡；缺口 = 长时间息屏后引擎死亡无 watchdog 重启）。

## 修复内容（壳侧 EngineService + Manifest）

1. **进程级 watchdog**（EngineService.kt）：
   - 引擎 listen 回调拿到端口后启动 startWatchdog()：每 60s 对 http://127.0.0.1:<port>/ 发 HTTP GET（裸 TCP connect 不够——引擎 accept 后即死）；
   - 死亡判定需两次确认（首次失败 5s 后复探，防抖动）；
   - 确认后 engineDiedProcessRestart()：写 engine-last-failure.txt → 广播 com.dsh.shell.ENGINE_DIED → 取消 watchdog → 15s keepalive alarm → stopSelf()。
2. **进程级重启而非进程内重启**：引擎在 app 进程内运行（libnode dlopen），进程内重复 init 会触发 node 断言 !init_called.exchange(true)（node.cc:840）→ SIGABRT 杀整个 app。因此死亡恢复 = alarm 在新进程里重启 service，走完整 init 路径。
3. **keepalive alarm**：ACTION_KEEPALIVE service intent，AlarmManager.setAndAllowWhileIdle(ELAPSED_REALTIME_WAKEUP, now+9min)；FGS 存活期间每 9min 自续；死亡后 15s 快速重启。scheduleKeepaliveAlarm(delayMs) 参数化。
4. **WAKE_LOCK**：Manifest 加 android.permission.WAKE_LOCK；重启窗口内 PARTIAL_WAKE_LOCK（setReferenceCounted(false), 75s）保 CPU 不睡；onDestroy 释放。
5. **常驻通知可点**：通知 setContentIntent → MainActivity（tap-to-wake），息屏后用户一键回到壳。
6. 保留队友 WIP 的 RestartPolicy（5/15/45s 有界重试）、ACTION_DIED 广播、failure 文件、ReliabilityDoctor UI；新增开发用 drill：am start-service --ez debug_kill_engine true 直接走死亡恢复路径。

## 附带修复（基线 invoke 阻塞项，非 T73 范围但验证必需）

- **jsonl 持久化 EACCES**：引擎默认 zstd 压缩，会话日志发布用 fs.link 原子交换；Android/SELinux 禁止 app 进程建硬链接（ln 实测 Permission denied）→ 每次 turn/end 报 EACCES ... link ... -> .../session.v4.jsonl.zstd。修复：dsh-session-persistence-jsonl 三处 link 站点（publishCurrentExclusive、generation.js、materializePOSIX）EACCES catch → fs.rename 回退。改在 build/payload-staging + repo/out/t30-probes 两份。

## 验证（真机 d25353bb，OnePlus 7T Pro，Android 12/API31）

| 项 | 结果 |
|---|---|
| 装机 + 基线 invoke（14 工具真执行，turn end=tool-calls，EACCES=0） | PASS（见 verify-baseline-invoke.md） |
| kill drill（--ez debug_kill_engine true） | PASS：77.4s 后新端口监听（alarm 进程级重启） |
| 息屏 ≥10min → 唤醒 → invoke 仍通（或冷启自恢复 ≤N s） | 见 verify-screenoff-10min.md（首轮被 device2 装机争用污染，已请 captain 排序，复测中） |

## 变更文件（本任务路径）

- android/src/com/dsh/shell/EngineService.kt（watchdog/alarm/wakelock/通知点击）
- android/AndroidManifest.xml（+WAKE_LOCK）
- repo/out/t30-probes/engine/node_modules/@deepseek-ai/dsh-session-persistence-jsonl/lib/{index.js,generation.js}（EACCES→rename 回退）
- android/build/payload-staging/...（同上，供 rebuild 持久化）
