# S-6 真机 · 体积/内存/启动基线实测（t60）

> **口径**：本目录是**真机 S-6 基线**（d25353bb，OnePlus 7T Pro / Android 12 / arm64-native），
> 对照模拟器口径证据在 `../README.md` §4.3（t25：RSS 108 MB）与 plan 补充档。**只登记不改他线件**。
> **任务**：t60 · **执行**：native1 · **日期**：2026-12-24 02:17–02:30（Asia/Shanghai）
> **被测应用**：`com.dsh.s1apk`（t44/t50 造包：APK 内嵌 engine.zip + libnode arm64，
> split APK arm64 `190,428,131 B` sha256 `c4f9a22b…`，installed base.apk primaryCpuAbi=arm64-v8a）。

## 1. 环境

| 项 | 值 |
|---|---|
| 设备 | d25353bb（OnePlus 7T Pro / HD1913，SDM855，8 GB RAM），Android 12 / API 31，arm64-v8a |
| 翻译层 | 无（native 真机；进程名 `com.dsh.s1apk` 直跑） |
| SELinux | Enforcing |
| WebView | com.google.android.webview 159.0.8154.107（code 815410703） |
| 电池/供电 | 采样时 status=5（充电中）level=100，screen-on，USB 连接；空闲电流 0–508 µA 量级 |
| 应用 | versionCode=0 minSdk=31 targetSdk=36（t44/t50 口径），debuggable |

## 2. 体积（真机安装口径，与设备无关）

| 对象 | 实测 | 换算 | 备注 |
|---|---|---|---|
| APK 变体 A（含 engine.zip，arm64 split，stored lib） | 190,428,131 B | 181.6 MiB | t43/t44 造包，stored+16K 对齐后；sha256 `c4f9a22b…`（登记见 T103-split README） |
| engine.zip（APK 内嵌件） | 24,108,644 B | 23.0 MiB | zip 字节（下载量口径） |
| 设备 `files/engine`（解压后目录） | 316,068 KB | 308.7 MiB | run-as du -sk；含解压树 + engine.zip 副本 + bin/engine.log |
| 安装后引擎目录 | `files/engine/`（单版本，无 hash 目录——t50 口径直接解包） | — | t50 真机安装口径 |

**阈值对照**：手册初版首包 ≤120MB——**超**（181.6 MiB）；PRD ≤180MB 目标——**贴线超**（181.6 MiB，
+1.6 MiB）；plan 触发线 220MB——未触发（181.6 MiB < 220MB）。落在两口径之间 ⇒ 按模板 §5.2 规则 2
**待阈值校准**，不由执行者放宽。注：181.6 MiB 是 stored lib 的 split APK 实测；若走压缩 lib
（t43 首版 deflate 口径 190.4 MB→更小未测）体积会降，属发布候选复评项。

## 3. 内存三档（真机实测，PSS 用 dumpsys，RSS/VmHWM 用 /proc/<pid>/status）

| 档 | TOTAL PSS | VmRSS | VmHWM（高水位） | 备注 |
|---|---|---|---|---|
| 冷启动→首页（am start 后 ~12 s 采样） | 407,279 KB（398 MB） | 439,392 KB（429 MB） | 471,672 KB（461 MB） | 65 线程；含 WebView sandbox 子进程外的 app 进程口径 |
| 空闲 10min（前台停留，屏幕亮） | 235,927 KB（230 MB） | 360,372 KB（352 MB） | 368,656 KB（360 MB） | 63 线程 |
| 会话等效负载（10 次页面 reload + 4 s 稳定，合成负载非真实模型会话） | 241,613 KB（236 MB） | 369,748 KB（361 MB） | 371,556 KB（363 MB） | 64 线程 |

**对照**：
- t25 模拟器口径 RSS 108 MB —— 真机冷启 VmRSS 429 MB（**3.97×**），空闲 352 MB（3.26×）；
  模拟器数字不可冒充真机，两套并列登记。
- 手册初版冷启 RSS ≤350MB —— **超**（429 MB VmRSS / 461 MB VmHWM）。
- PRD 预算：RSS 峰值（含子进程）≤1.2GB、堆上限 768MB —— 真机三档全部远在预算内（峰值 461 MB）。

**判定口径**：落在手册初版（350MB）之外、PRD（1.2GB）之内 ⇒ **待阈值校准（发布口径，交负责人复评）**，
不擅自判 Go/No-Go（见模板 §5.2 规则 2）。

## 4. 启动/首屏（真机冷启时间戳链）

```
02:29:04.251  ActivityManager Start proc com.dsh.s1apk（进程拉起）
02:29:04.410  WebViewFactory Loading 159.0.8154.107
02:29:08.479  engine extracted: files/engine（APK 内 engine.zip 解包，≈4.0 s）
02:29:11.487  engine ready, loading http://127.0.0.1:8788/（引擎起服 ≈3.0 s）
（页面渲染：登录页 DOM 已确认渲染——t57 CDP 取证；本跑未埋 first-paint 探针，如实记）
```
- **进程拉起 → engine ready ≈ 7.2 s**（含 APK engine.zip 解包 4.0 s + 引擎起服 3.0 s）。
- am start -W TotalTime=452 ms（Activity 启动口径，非引擎口径）。
- PRD 参照：引擎冷启 P50≤5s/P90≤9s —— 7.2 s 单次实测**超 P50 目标**（单样本，不判 No-Go，
  记入基线；P50/P90 需多样本复测，本卡单跑口径）。
- WebUI 首屏 P50≤2.5s —— 未埋首屏探针（t57 已证登录页视觉渲染，本卡不重复），记未测。

## 5. CPU/功耗档

- 合成负载（10 次 reload，15.2 s 墙钟）：`/proc/<pid>/stat` utime+stime 增量 136 ticks
  （USER_HZ=100）≈ **1.36 s CPU / 15.2 s ≈ 9% 单核**（用户 0.91 s + 系统 0.45 s）。
- 电池：采样时充电中（status=5），空闲电流 0–508 µA 量级；**未做受控放电功耗档**（充电态采样
  无意义，如实记未测）。

## 6. 判定

- **体积**：变体 A 181.6 MiB —— 超手册 ≤120MB、贴线超 PRD ≤180MB、未触发 220MB 复评线
  ⇒ **待阈值校准**（规则 2）。
- **内存**：三档 PSS 230–398 MB / RSS 352–461 MB —— 超手册冷启 ≤350MB、在 PRD ≤1.2GB 内
  ⇒ **待阈值校准**（规则 2）。
- **启动**：engine ready 7.2 s（单样本超 P50≤5s 目标）；首屏未埋探针。
- **综合**：**部分通过 / 待阈值校准**——数据齐、阈值落在两套口径之间，交负责人统一口径后再判 Go/No-Go。

## 7. 遗留

- 弱网 300KB/s 下载进度 UI：D-3 A 口径下不属首发路径，本卡未测（模板 §3.3 保留）。
- WebUI 首屏耗时探针、引擎冷启 P50/P90 多样本：未做（本卡单跑基线口径）。
- 真实模型会话档（无设备鉴权/API key，如实用合成负载替代）：真实会话内存档待环境就绪复测。
- 功耗档：充电态采样无效，待电池放电态受控复测。
- APK 压缩 lib 变体体积（deflate vs stored）：发布候选复评项。
- 设备档位：仅 1 台真机（高档 OnePlus 7T Pro），plan 的 3 台档位未覆盖——如实记。

## 8. 证据文件

`01-am-start.txt`（am start -W）、`02-engine-ready-log.txt`、`03-cold-meminfo.txt` +
`03-cold-procstatus.txt`、`04-idle-meminfo.txt` + `04-idle-procstatus.txt`、
`05-session-meminfo.txt` + `05-session-procstatus.txt` + `05-session-cpu-header.txt`（CPU ticks 原始）、
`06-cold-start-timing.txt` + `06b-page-load-timing.txt`（时间戳链）、
`07-engine-dir-size.txt`（du -sk）、`08-battery-idle.txt`。
