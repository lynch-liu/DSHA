# 真机验收 run 汇总（空模板）

> **初始状态：全部 NOT RUN。** 复制到 `acceptance/<run-id>/RUN-RESULT.md` 后填写；未执行/无证据不能改 PASS，最终 Go/No-Go 由负责人/发布评审签署，不由采集脚本或执行人自批。

## 1. 运行标识

| 字段 | 实测后填写 |
|---|---|
| run-id / 日期时间（含时区） | 待填 |
| 执行人 / 复核人 | 待填 |
| 设备序列号或统一代号、型号/SoC/RAM/存储 | 待填 |
| Android release / API / security patch；SELinux；WebView provider+version | 待填 |
| 是否真 arm64（A3 三条件 + qemu 标记） | 待填（须为真机） |
| OEM/ROM/版本、屏幕 size/density、电量/温度/充电 | 待填 |
| 候选 APK 绝对来源/版本/versionCode/minSdk/targetSdk/ABI/签名摘要/SHA-256 | 待填 |
| 引擎包/壳 commit、真实 applicationId、Launcher Activity、引擎进程名 | 待填 |
| 网络/测试账号/模型/是否录制、是否首次安装/解压 | 待填（不写凭据/token） |
| 采集器脚本版本/文件哈希、退出码、`automated/run-status.json` 路径 | 待填 |
| 证据归档时间、脱敏说明、已知偏差/被污染轮次 | 待填 |

## 2. 八项结果（仅据本 run 证据）

| 编号 | 主题 | 状态 | 关键原值/结论摘要 | 证据路径 | 未覆盖/偏差 |
|---|---|---|---|---|---|
| 01 | 设备身份与接入基线 | NOT RUN |  |  |  |
| 02 | 候选 APK、安装、启动与首轮对话 | NOT RUN |  |  |  |
| 03 | WebView 真实内核、UI 交互与降级 | NOT RUN |  |  |  |
| 04 | 引擎进程、端口、fd、控制通道与宿主禁用 | NOT RUN |  |  |  |
| 05 | 启动时延（区分代理值与正式 KPI） | NOT RUN |  |  |  |
| 06 | 内存、CPU、GPU、功耗热 | NOT RUN |  |  |  |
| 07 | 后台、弱网、异常恢复、OEM | NOT RUN |  |  |  |
| 08 | 权限、安全、体积与发布门禁 | NOT RUN |  |  |  |

状态只用 `PASS / FAIL / BLOCKED / NOT RUN`。`BLOCKED` 写具体缺失（权限/工具/功能未实现等）；`PASS` 必须引用已核验原始证据并满足清单判据。

## 3. 正式性能 KPI 原始样本摘要（无样本填「未测」）

| 指标 | 口径来源 | 样本数/设备档位 | 实测分布（不得用 fake/模拟器） | 正式判定 |
|---|---|---|---|---|
| 冷启动到可交互 P50≤5s / P90≤9s | PRD:112 | 未测 | 未测 | NOT RUN |
| 引擎冷启 P50≤5s / P90≤9s；WebUI 首屏 P50≤2.5s | PRD:576 | 未测 | 未测 | NOT RUN |
| 工具调用桥往返 P50≤15ms | PRD:576 | 未测 | 未测 | NOT RUN |
| 首启到首次成功对话 P50≤60s / 失败率≤3% | PRD:110 | 未测 | 未测 | NOT RUN |
| 冷启 RSS 初版≤350MB；全会话 RSS 峰值≤1.2GB；堆≤768MB | S-6 / PRD:576 | 未测 | 未测 | NOT RUN |
| `am start -W TotalTime` / host roundtrip（仅代理，不代替以上 KPI） | 本清单 05 | 未测 | 未测 | 仅记录 |
| 下载≤15s / 安装≤30s / 稳态 RSS≤300MB / 交互 P95≤120ms / FPS | 任务示例，磁盘未找到正式阈值（清单 §1.1） | 未测 | 未测 | 不判定；待负责人确认口径 |

## 4. 未覆盖、冲突与签署

- 未验证真机/OEM 范围：待填。
- 手册初版 vs PRD 阈值冲突：待填实测对照或「未到冲突区间」；不得自行放宽。
- 失败/缺陷链接（含失败证据路径，不隐藏）：待填。
- 执行人签署/日期：待填。复核人/日期：待填。负责人发布决定：待填（本模板不预填 Go）。
