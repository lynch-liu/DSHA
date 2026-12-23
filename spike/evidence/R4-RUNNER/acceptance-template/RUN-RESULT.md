# RUN-RESULT · OnePlus 7T Pro 真机采集（t25）

> **状态（2026-12-23 21:40）**：真机 d25353bb 机器可采部分**已全部完成**（Preflight/Launch/Memory/Background exit 0，原始证据落盘）。本文件只汇总**已落盘原始证据**的状态；Go/No-Go 由负责人按 `acceptance-checklist.md` 阈值签认，脚本 exit 0 不等于通过。

## 设备与环境

| 项 | 值 | 来源 |
|---|---|---|
| 序列号 / 机型 | d25353bb / OnePlus HD1913（OnePlus 7T Pro，SD855 msmnile） | Preflight |
| Android / API | 12 / 31（security_patch 2022-12-05，build SKQ1.211113.001，display HD1913_11_F.22） | Preflight |
| ABI | ro.product.cpu.abi=arm64-v8a；abilist=arm64-v8a,armeabi-v7a,armeabi；uname -m=aarch64；emuSignals=0（真机非模拟器） | Preflight |
| SELinux | Enforcing（零售默认口径） | Preflight |
| WebView | com.google.android.webview 159.0.8154.107（major 159 ≥120，全功能基线满足；真机样本，与模拟器 124/149 分开记） | Preflight |
| GPU | GLES 行 "Qualcomm, Adreno (TM) 640, OpenGL ES 3.2 V@0502.0"；无 SwiftShader/Lavapipe token；**hardware_candidate_requires_human_review——硬件 GPU 生效待人工确认第③④项** | Preflight |
| 页大小 | getconf PAGESIZE=4096（4 KB）→ 16 KB 页加载项在本机 **N/A**（不适用，非未测） | Preflight |
| 显示 | 1440x3120，density 600（override 560） | Preflight |

## 八项状态

| # | 项 | 状态 | 关键原值 | 证据目录 |
|---|---|---|---|---|
| 01 | 设备身份与接入资格 | **PASS（脚本门槛全过）** | A1–A8 全过；GPU 组合判据①②自动满足，③④待人工 | `01-device-baseline/20261223T131400Z/` |
| 02 | APK 安装与启动 | **PASS（自动部分）** | install Success；base APK sha256 主机/设备一致（3590780f…，24,167,154 B）；3 冷 1 暖 Status ok | `05-startup-latency/20261223T131600Z/` |
| 03 | WebView 内核与交互 | **部分**：内核 PASS；交互 P0 待人工 | 系统 WebView 159.0.8154.107 ≥120；devtools socket 空（本构建 WebView 不可调试，不伪造） | `03-webview-ui-interaction/20261223T131700Z/` |
| 04 | 引擎进程/端口/fd | **部分（自动原始已采）** | 引擎根 PID 5481（uid u0_a293，单进程应用无 `:engine` 服务）；fd 可经 run-as 列出；监听/服务/桥往返/握手注入待人工或后续成品 | `04-engine-process-channel/20261223T131700Z/` |
| 05 | 延迟 | **原值登记（不判 KPI）** | 冷启 WaitTime 226/240/214 ms（host roundtrip 305/328/297 ms）；暖 76 ms（170 ms）。**am start -W 代理值≠T1/T2/T3；T1/T2/T3 仪器化 NOT RUN** | `05-startup-latency/20261223T131600Z/` |
| 06 | 内存 | **原值登记，预算内** | 冷启 RSS 108.07 MB；settled 105.78 MB；空闲 10min 106.13 MB（实际等待 600.003 s）；VmHWM 合计 110.83 MB；PSS 17.28 MB；空闲 CPU≈0%。均 ≤S-6 冷启 350MB 线，亦低于 §1.1 候选 300MB 稳态预算（只报原值不判过） | `03-memory/20261223T131700Z/` |
| 07 | 后台保活 | **自动采样 PASS** | HOME 切后台 5/15min：engine_alive=True、同根 PID（5481）、RSS 74.29/79.55 MB；回前台交互与 OEM 项 NOT RUN | `07-background/20261223T131900Z/` |
| 08 | 权限/安全/包体 | **部分** | 包/电池/哈希原始已随 01/02 采集；权限矩阵/深链/安全审阅待人工 | — |

## 口径与边界（照 checklist §0.2/§1.1）

- 脚本只采集不判定；本表 PASS 指「门槛项有原始证据且自动判据满足」，性能 KPI（T1/T2/T3）与 GPU 硬件确认、OEM 保活、真实会话负载均**未由脚本完成**，不得据此宣布整机 Go。
- §1.1 候选预算（下载≤15s/安装≤30s/稳态 RSS≤300MB/P95≤120ms/FPS）无正式阈值出处：安装已计时（Success 往返 <1s，含增量安装）；其余只登记原值。
- 本机 4 KB 页：16 KB 页加载（RD-12）在本机不适用；该问题仍需 16 KB 页真机回答（见 real-device-only.md）。
- 模拟器（5554/5556，软件渲染）数据未用于任何真机结论。

## 待人工/后续项

GPU ③④确认、03 交互 P0 六项、04 端口/fd/桥/握手、05 T1/T2/T3 仪器化、06 真实会话负载与功耗、07 OEM 白名单/弱网/熔断、08 权限/深链/安全审阅与 Go 签署。
