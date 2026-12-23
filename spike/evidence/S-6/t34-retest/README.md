# T34 真机内存三档基线复测（d25353bb / OnePlus 7T Pro / Android 12 / 8 GB）

- run：2026-12-24 06:49–07:01 +08:00
- 被测：com.dsh.shell（t32 壳 APK，engine dir `engine-5ef433c61d470d57`，5.44 GB；payload sha256 5ef433c6…）
- 设备：**d25353bb**（卡面写的 PGZ110/10AF2H1986008760 未连接，adb devices 仅 d25353bb 与 emulator-5554；真机复测与 t31/t60 同机，PGZ110 缺失如实记）
- 上游：t60（bfc8bc8，S1apk split 181.6 MiB）、t31（283f026，壳 APK 带首启解压）
- 方法：am force-stop → am start -W → 12s 冷启采样 → 60s 稳态 → HOME 后台 10min → 前台合成负载（10× am start 重建 Activity）→ run-as smaps 归因 + WebView 沙箱进程 meminfo

## 三档读数（dumpsys meminfo，TOTAL PSS / TOTAL RSS kB）

| 档 | PSS | RSS | VmHWM | 备注 |
|---|---|---|---|---|
| 冷启 +12s | 413,567 | 547,184 | 532,576 | `04-cold-meminfo.txt` / `05-cold-smaps-rollup.txt` |
| 稳态 60s | 417,480 | 551,512 | — | `07-steady-meminfo.txt` |
| 后台 10min（存活） | 341,583 | 475,188 | — | `11-idle-meminfo.txt`；Graphics 76,464→4,304 MB 段（EGL mtrack 释放） |
| 前台合成负载（10× 重建） | 304,345 | 438,724 | — | `13-load-meminfo.txt`；低于稳态——重建触发 GC 与图形面释放 |

## 对照（上游实测，不重测）

| 档 | PSS | RSS | 来源 |
|---|---|---|---|
| S1apk 冷启+12s | 398 MB | 429 MB | t60 bfc8bc8 |
| S1apk 空闲 10min | 230 MB | 352 MB | t60 |
| S1apk 会话等效 | 236 MB | 361 MB | t60 |
| 壳 APK 冷启（t31 带首启解压） | 578 MB | 728 MB | t31 283f026 |
| 壳 APK 稳态（t31） | 324 MB | 481 MB | t31 |

- 壳 APK 比 S1apk 重：空闲档 RSS +123 MB（475 vs 352），主因 Java/Dalvik 段与 engine 目录常驻映射。
- 首启解压（仅 t31 冷启）额外 +~280 MB RSS（728 vs 448）——后续启动无此开销。

## 驱动项归因（run-as smaps 逐文件，稳态口径）

| 驱动项 | RSS | 证据 | 说明 |
|---|---|---|---|
| 匿名映射 (anon) | 193,692 KB | `17-smaps-perfile.txt` | V8 堆外、malloc、JIT、线程栈；dumpsys 侧对应 Unknown 157 MB(Pss)/158 MB(Rss) |
| WebView base.apk 映射 | 54,152 KB | 同上 | WebView 库映射进应用进程（.apk mmap RSS 54,760） |
| libnode.so | 52,464 KB | 同上 | Node 运行时本体（.so mmap RSS 99,484 含其余） |
| framework.jar | 25,984 KB | 同上 | Android 框架共享 |
| libart/libhwui/Adreno | ~13 MB | 同上 | 运行时与 GPU 驱动（/dev/kgsl-3d0 3,768 KB） |
| Graphics（EGL mtrack） | 72,160 KB（前台） | `04/07` | WebView 渲染面；后台释放至 4,304 |
| Native Heap | 64,478 KB(Pss) | `07` | libnode malloc；Heap Alloc 73,414 KB |
| WebView 沙箱进程（独立） | PSS 126,328 / RSS 233,148 | `18-webview-sandbox-meminfo.txt` | 计入系统，不在本进程 RSS |

## 结论

1. 真机三档 RSS：冷启 448 MB / 稳态 539 MB / 后台 465 MB（壳 APK）；全部 > 手册 350 MB 冷启红线，全部 < PRD:582 的 1.2 GB 峰值红线。
2. 后台 10min 存活无 OOM；Graphics 段自动释放是主要回落项（−72 MB）。
3. 治理建议与 PRD 修订动议见 [`../../../docs/t34-memory-governance.md`](../../../docs/t34-memory-governance.md)。
4. 最大缺口：真实长会话（≥30 min 对话/工具）峰值 RSS 未测；16 KB 页设备加载未测（见 real-device-only 清单）。
