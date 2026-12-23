# R4-RUNNER · 真机验收证据空模板

这是**空白模板**，不是一次实测。八个子目录只有 `.gitkeep` 占位；不要在这里填结果。

- 执行规范与每项判据：[`../acceptance-checklist.md`](../acceptance-checklist.md)
- 只能真机独占验证的清单：[`../real-device-only.md`](../real-device-only.md)
- 采集脚本：[`../../../tools/device-bench.ps1`](../../../tools/device-bench.ps1)

## 新开 run

在 `repo` 根目录，用唯一的 `<run-id>` 复制本目录到 `acceptance/<run-id>`，然后才写入该次 run。可以把 `automated/` 交给脚本的 `-OutputDir`（须尚不存在或为空）；脚本输出的 `manifest.sha256` 不覆盖人工新增文件，交付时另列人工证据清单与可选哈希。

```powershell
$runId = '<YYYYMMDD-HHMM>-<device>-<build短哈希>'
$runDir = "spike/evidence/R4-RUNNER/acceptance/$runId"
Copy-Item -Recurse -LiteralPath 'spike/evidence/R4-RUNNER/acceptance-template' -Destination $runDir
# 然后用真实序列号/包名/Activity/APK，以 -Mode All 写入 "$runDir/automated"
```

## 每个 run 的文件

```text
acceptance/<run-id>/
  README.md              # 从本模板复制；填设备/构建/执行人/时间
  RUN-RESULT.md          # 从模板复制；八项状态汇总，初始全部 NOT RUN
  automated/             # 仅当次真实脚本原始输出；不得放 fake-adb 夹具
  01-device-baseline/    # 人工补：关于手机截图、GPU复核
  02-artifact-install-launch/
  03-webview-ui-interaction/
  04-engine-process-channel/
  05-startup-latency/
  06-memory-cpu-gpu/
  07-background-network-recovery/
  08-security-release/
```

每个编号目录新增 `result.md`：状态（`PASS/FAIL/BLOCKED/NOT RUN`）、结论、证据相对路径、未覆盖/偏差。只有实际证据满足 `acceptance-checklist.md` 的判据才可写 PASS；脚本退出 0 不等于 PASS。没测的保持 `NOT RUN`，失败的照实归档；敏感 token/密码/cookie 不入仓。

## 编号与采集器原始文件索引

| 编号 | 主题 | `automated/` 主要原始证据（以脚本实际输出为准） | 仍需人工/仪器/成品 |
|---|---|---|---|
| 01 | 设备身份与接入基线 | `00-host-adb-version.txt`、`00-adb-devices-l.txt`、`01-adb-state.txt`、`02-getprop.txt`、`03-uname-m.txt`、`04-getenforce.txt`、`05-wm-size.txt`、`05-wm-density.txt`、`06-dumpsys-webviewupdate.txt`、`07-dumpsys-SurfaceFlinger.txt`、`07-gpu-signal-source.txt`、`08-df-data.txt`、`08-proc-meminfo.txt`、`09-dumpsys-battery.txt`、`10-device-date.txt`、`11-clock-ticks.txt`、`12-getconf-pagesize.txt` | 关于手机/ROM 截图、GPU 硬件归属人工复核（四项组合判据见清单 01）、非默认 SELinux 裁定、16 KB 页设备加载复核 |
| 02 | 候选 APK、安装、启动、首轮对话 | `app/{dumpsys-package,pm-path,installed-base.sha256}.txt`、`launch/*-am-start.txt`、`launch/*-activities.txt`、`screens/*.png`、`summary.json`、`run-status.json` | 主机 APK 哈希/签名/ABI、安装计时探索值、真实引导/登录/首条消息/首对话记录、崩溃原始日志 |
| 03 | 真实 WebView 内核与交互 | Preflight 的 `06-dumpsys-webviewupdate.txt`；Launch `launch/*-gfxinfo*.txt`、`screens/*.png` | 可调试时 devtools 真实版本自证、点击/输入/滚动/返回录像截图、错误/降级页、仪器化首屏与交互时延（脚本不算） |
| 04 | 引擎进程、端口、fd、控制通道、S-3 | `memory/*-{pidof,ps}.txt`、`launch/*-activities.txt`、`00-host-adb-version.txt`、`02-getprop.txt` | services/notification/listening/fd 原值（含权限拒绝）、端口协商与占用回归、桥往返测量、30s 握手故障注入、带禁用清单真机日志 |
| 05 | 启动时延 | `launch/*-am-start.txt`（`TotalTime/WaitTime` 仅为 Activity 代理）、`summary.json.launch`（主机 roundtrip） | 壳/引擎埋点或等效仪器测得的 T1/T2 真正指标、足够样本的 P50/P90、档位与温度记录 |
| 06 | 内存、CPU、GPU、功耗热 | `memory/NN-<phase>-UTC-*`（根目录）、`memory/am-start.txt`、`memory/force-stop.txt`、`summary.json.memory_samples`、`07-*`、`09-dumpsys-battery.txt` | 真实会话/工具负载峰值、PSS/RSS 派生表、堆上限来源、多时点 CPU/热/功耗、8h 空载对照 |
| 07 | 后台、弱网、异常恢复、OEM | `background/send-home.txt`、`background/checkpoint-*min-{activities,deviceidle,whitelist}.txt`、各检查点 `memory-*background-*` 快照、`summary.json.background` | 回前台交互、空闲停服/常驻开关、弱网/拔网、杀进程退避/熔断/会话恢复、厂商白名单前后与 Soak 耗电；脚本只采样不判过 |
| 08 | 权限、安全、体积、发布 | `app/*`、`09-dumpsys-battery.txt`、`summary.json`、`manifest.sha256` 作为辅助输入 | 权限/深链授权与拒绝全链路截图、安全审阅、成品 APK 精确体积构成、存储/升级行为、负责人签署 |

更细的执行命令、阈值来源与判定条件一律以 [`../acceptance-checklist.md`](../acceptance-checklist.md) 为准。模板不含也不预填任何实测数字。
