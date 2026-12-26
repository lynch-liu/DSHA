# M2a 集成验证轮（真机 d25353bb，LineageOS 24 / API 37）

日期：2026-12-26 · 引擎 sha16=c9d3f40aed4efb02 · shell.apk 336,565,674B（含 FR-CAP-3/FR-CAP-4/FR-SHK-1..5）

## 集成修复（队长，2 个提交）

1. **d0effc0** manifest 移除 rikka.shizuku.ShizukuProvider 声明——shizuku-api-13.1.5.jar 不含该类，启动期 installProvider ClassNotFoundException 打死进程（logcat 实证）。Shizuku 走客户端 API，宿主无需声明 provider。
2. **f210197** LocalAdb.kt:369 加 `if (context == null) return` 守卫——onResume() 在 EngineService 调用 LocalAdb.install() 之前执行导致 context!! NPE。

## t77 冒烟重放（session-a0efe613，14/14 真执行）

- screen_read：REAL 12 nodes，focused android.widget.FrameLayout 1440x3120（真读屏，含 TextView 时间）
- screen_tap：tap_timeout（与 API31 相同，非回归）
- notification_list 5 条 / app_launch ok / contacts_search ok / clipboard_empty 预期
- approval 8/8 auto-approval 生效
- 权限重授后 screen_read 从 0 nodes → 真树（enabled_accessibility_services + allow_listener）

## FR-CAP-3 取消语义（session/cancel）

- session/cancel → {ok:true, accepted:true}；turn/end reason=stop/completed
- 取消后无继续工具调用，进程存活（watchdog probe :41875 → HTTP 401）

## t73 息屏冷启

- KEYCODE_SLEEP → Dozing → force-stop → am start → 引擎 boot（port 43193）——backgroundStartDeferred WIP 路径在 API37 有效，无 FGS 后台启动拒绝

## Shizuku 待办（2026-12-27 已解除）

- 用户已在 Shizuku 内授权 com.dsh.shell；补齐送达、user-service、AIDL 打包后，`adb_shell id` 真机返回 `via=Shizuku` / `uid=2000(shell)`。见 [M2A-SHIZUKU-BINDER/RESULTS.md](../M2A-SHIZUKU-BINDER/RESULTS.md)。

## 坑备忘

- t77 事件流里工具调用是 {"type":"tool/call"} 结构，不存在 capability/invoke 字样（那是桥内部方法名）
- session json 位于 files/dsh-home/storages/session_projcache/sessions/session-<id>.json；run-as 可读，adb pull 原始路径 Permission denied 须 cat 中转
- PS 5.1 内联双引号 JSON 必坏——一律写文件 + curl --data-binary @file
- adb reverse 在本机不通（connection refused），用 adb forward
