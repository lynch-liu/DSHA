# t31 M1 真机验收 — 壳 APK（com.dsh.shell，repo@637cbe8 android/build.ps1 正式签名件）

- 设备：OnePlus 7T Pro（d25353bb，真 arm64 / Android 11 API31 / SD855 / 4 KB 页 / SELinux Enforcing）
- 证据目录：`repo/spike/evidence/M1-ACCEPT/`（01–12 编号）
- 口径：机器可采项全过即报；交互目检项移交设备持有者。capability/list 冒烟依赖 t32（CapabilityHub 接线），本卡未跑该项。

## ① 安装 + 冷启首屏

| 项 | 结果 | 证据 / 原文 |
|---|---|---|
| 安装 | PASS | `install -r` 7.1 s Success；versionName 0.1.0-dev, minSdk31/target36（02/04 前后 pm path） |
| 增量重启冷启 | PASS | am start → 首 resumed 538 ms → `engine listening`（ControlChannel fallback listen port=39167）→ `webview page finished`（03-first-screen.png） |
| 真·首启（卸载重装） | PASS | unpack 16598 条目 **5900 ms**（EngineInstaller 原文）→ `.installed` → rename → symlink → engine started → listen → page finished；**am start→page finished 12.1 s**（04-true-cold-logcat.txt / 05-true-cold-firstscreen.png） |

## ② 多轮启停稳定性（T111 退化口径）

10 轮 force-stop → 唤醒+解 keyguard → am start → page finished：**10/10 OK，avg 549 ms**（区间 464–655 ms），无失败无崩溃。证据 `06-multiround.jsonl`。（t29 README 20 轮口径一致。）

## ③ 内存三档 + 后台保活

| 档 | TOTAL PSS | TOTAL RSS | VmHWM | 证据 |
|---|---|---|---|---|
| 冷启首屏（含 unpack） | 578,760 kB | 728,748 kB | — | 07-meminfo-cold.txt |
| 前台稳态（15 s） | 324,285 kB | 480,892 kB | 395,860 kB | 12-meminfo-steady.txt |
| 后台 5 min（HOME） | 329,147 kB | 479,404 kB | — | 08-meminfo-bg5.txt，进程存活 |
| 后台 15 min（HOME） | 262,065 kB | 413,308 kB | — | 09-meminfo-bg15.txt，**进程存活（同 PID 17443）** |

**保活结论**：HOME 后台 5/15 min 进程均存活，PSS 从 329→262 MB 回落，无 OOM/杀进程。OxygenOS 侧：Doze light+deep 均 enabled；`appops RUN_IN_BACKGROUND/RUN_ANY_IN_BACKGROUND` default allow（无后台限制）；不在 doze whitelist（0 条，FGS 通知保活口径下正常）。

**内存红线（如实记录，不预填 Go/No-Go）**：PRD 目标 RSS ≤300 MB；实测冷启 RSS 728 MB / 稳态 RSS 480 MB / VmHWM 395 MB，**均超线**。驱动项：Node 运行时 native heap 61 MB + WebView Graphics 80 MB + 292.6 MB 载荷闭包闭包上限（dsh-host-apiproxy/sherpa-onnx 缺包未装）。是否达标交负责人按 PRD 行号拍板；M1-readiness 简报应记入。

## ④ 崩溃日志

`logcat -b crash` 与 events 缓冲（am_anr/am_crash/am_proc_died）：**com.dsh.shell 零条目**；仅系统其他应用（oplus/gallery/photos）正常死亡噪声。证据 `11-crash-buffer.txt`。

## ⑤ 权限矩阵（机器可采口径）

manifest 声明 4 项全部登记有效：INTERNET granted=true、FOREGROUND_SERVICE granted=true、FOREGROUND_SERVICE_SPECIAL_USE（声明）、POST_NOTIFICATIONS（声明，运行时态）。**T112 specialUse FGS 通知实际显示**：NotificationRecord pkg=com.dsh.shell id=1 channel=engine importance=2 在列（前台服务保活生效的直接证据）。证据 `10-permission-matrix.txt`。

14 项 PermissionCatalog 原生权限页属 T109（dev 桥未建），不在本卡机器口径，交互目检移交设备持有者。

## ⑥ OEM 保活矩阵（OxygenOS）

见 ③：Doze 双档 enabled、appops 无后台限制、FGS 通知在列、5/15 min 存活。OxygenOS 特有「自启动/省电白名单」页交互项移交设备持有者补录。

## 移交设备持有者

- 交互目检：首屏人工目检、多轮启停视觉复核、OxygenOS 省电白名单页设置前后行为截图。
- capability/list 冒烟（14 工具注册）：依赖 t32 CapabilityHub 接线后补跑。
- 内存红线拍板：按 PRD 行号对照 ③ 表，负责人签 Go/No-Go。
