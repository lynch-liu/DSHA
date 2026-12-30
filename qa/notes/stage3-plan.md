# 阶段 3 分组计划（QA-T9，spec-writer）

- 依据：`notes/prd-audit/fr-matrix.md`（66 FR 条目）+ `prd-audit-report.md`（覆盖度结论）+ KANBAN §3 阶段 3 口径
- 口径：R1 声明式 spec / R3 结构化断言 / R9 矩阵唯一事实源（本计划不写矩阵 JSON，登记由队长做）/ R12 证据纪律
- 纪律：D-QA-7——本阶段纯编写，不碰设备；设备触碰型用例照写（声明式），执行等用户放行
- 已闭环切片 5 FR **剔除**（用例已在盘，矩阵已登记）：FR-ONB-1、FR-ONB-2、FR-UI-1、FR-UI-3、FR-ENTRY-1、FR-ENG-2（注：FR-ONB-2 由 T4b 补写，共 6 条目闭环，矩阵已登记）

## 1. FR 组划分与批次

| 组 | FR 清单（剔除后） | 优先级 | 依赖 | 建议层级 | 状态 |
|---|---|---|---|---|---|
| shk 皮肤/Shizuku 组 | FR-SHK-1/2/3/4/5（FR-PERM-* 归 perm 组） | P1 | L4 驱动（QA-T5 emulator/real，CDP+uiautomator） | L4（UI 引导/卡片）、L5（FR-SHK-3 自连 ADB 真机专项，real only） | **首批已写**（见 §2） |
| upg 升级组 | FR-UPG-1/2/3/4/5/6/7/8 | P1 | L1 host-engine 驱动（QA-T8）已就绪；L5 需设备放行 | L1（验签/下载健壮性/journal 主机门禁）、L5（全链/回滚真机） | **首批已写**（见 §2） |
| diag 诊断组 | FR-DIAG-1/2/3（FR-DIAG-4/5/6 缺失/登记项，**不写用例**，R6 如实） | P1 | L4 驱动 | L4（体检入口/引擎管理页）、L3（日志轮转取证，emulator） | **首批已写**（见 §2） |
| perm 权限组 | FR-PERM-1/2/3/4/5/7（FR-PERM-6 为 📝 登记项，不写） | P2 | L4 驱动；FR-PERM-4 依赖 Web 侧 permission_missing 卡片 | L4（权限页逐项状态/深链回页） | 待批次 2 |
| cap 能力桥组 | FR-CAP-1..7 | P2 | L2 桥契约驱动（JVM）；U-9 开放项（0.4 android 插件 engines 门禁复验） | L2（RPC/socketpair 契约）、L3（后台屏 API34+，emulator） | 待批次 2 |
| auto 自动化组 | FR-AUTO-1..8 | P2 | L2/L4；FR-AUTO-4 已真机闭环（FR-AUTO-DEVICE-CLOSED.md），用例按复验口径写 | L2（TriggerHub JVM 49/0 口径）、L4（管理 UI） | **批次 3 已写**（见 §4） |
| compat 兼容组 | FR-COMPAT-1/2/3 | P2 | L4（t5/t21 真机验收口径已立） | L4（别名 200+X-DSH-Compat 头、管理页⑤清单） | **批次 3 已写**（见 §4） |
| ui 界面组 | FR-UI-2/4/5/6/7/8/9/10（FR-UI-1/3 已闭环剔除） | **P3 待裁决** | M3 裁决项 D-2（分区口径陈旧）、D-4（三语键数 383 vs 311） | L4 | **批次 4 已写**（UI-SET-002 等 7 条，D-2/D-4 注释标注待裁决；FR-UI-9 LAN 专项未写、FR-UI-10 由 DIAGDOCTOR 覆盖） |
| entry 入口组 | FR-ENTRY-2/3/4/5/6（FR-ENTRY-1 已闭环剔除） | **P3 待裁决** | M3 裁决项 D-3（深链 host 高估：实现仅 5 host） | L4/L5 | **批次 4 已写**（ENTRY-DEEP-002 等 5 条，D-3 注释标注待裁决） |
| eng 引擎组 | FR-ENG-1/3/4/5/6/7（FR-ENG-2 已闭环剔除） | **P3 待裁决** | M3 裁决项 D-1/D-5（插件清单脱节 D-QA-6：spec 保持 PRD 口径，装机 FAIL=真实发现） | L1（libnode/profile）、L3/L4（市场装卸热加载） | **批次 4 已写**（ENG-RUNTIME-001 等 7 条，ENG-PLUG-002 按构建清单 8+4 锚定，D-1/D-5 注释标注） |
| onb 开机组 | （FR-ONB-1/2 已闭环剔除，无剩余 FR） | — | — | — | 无需批次 |

## 2. 首批（batch 1）交付：shk + upg + diag

不受 M3 裁决影响（三组均无 D-1..D-5 偏差条目；FR-SHK/UPG/DIAG 与 PRD 声明一致或偏差已在 PRD 自标 ❌）。

| 用例 id | FR | 层级/执行面 | 摘要 |
|---|---|---|---|
| SHK-GUIDE-001 | FR-SHK-2 | L4/native | Shizuku 区四入口（授权/打开/安装/开发者选项）可达（设置页②） |
| SHK-CARD-001 | FR-SHK-4 | L4/native | Shizuku 未就绪卡片在位、就绪后自动继续（ShellAccess 双通道探针口径） |
| UPGSIGN-001 | FR-UPG-2 | L1/engine | sha256/Ed25519 不符拒装、不切 current（主机 manifest 门禁，零设备） |
| UPGCHECK-001 | FR-UPG-1 | L5/device | 检查更新→下载→验签→暂存→重启→提交全链（stable/beta、双确认） |
| DIAGDOCTOR-001 | FR-DIAG-2 | L4/native | ReliabilityDoctor 一键体检入口与标题在位（设置页⑥诊断） |
| DIAGMGMT-001 | FR-DIAG-3 | L4/native | 引擎管理页状态卡+检查更新+高级区（回滚入口）在位 |

- FR-SHK-1（一键装 Shizuku APK，含构建期哈希+签名校验）建议 L4 用例随批次 2 与 perm 组同批（安装动作有写设备面，D-QA-7 下执行挂起但可写）。
- FR-SHK-3（自连 ADB）L5 real-only，批次 2 补写；FR-UPG-3/4/5 回滚链路真机触发未验（U-3），批次 2 补写回滚专项。
- FR-DIAG-1（日志轮转取证）L3 emulator，批次 2 补写。
- FR-UPG-6/7/8（下载健壮性/APK 独立/JSONL journal）主机门禁口径，批次 2 补写。

## 3. M3 裁决项影响面（待用户裁决后动）

- **eng 组**：D-1（FR-ENG-2 插件清单脱节=D-QA-6，队长已裁决 spec 保持 PRD 口径）+ D-5（FR-ENG-7 工具面部分缺失）→ 裁决前不新增 eng 组用例；已闭环的 eng-plugins-001 装机 FAIL 按真实发现上报。
- **entry 组**：D-3（FR-ENTRY-1 深链 host 高估）→ 回写 PRD 或补实现二选一，裁决后按最终口径重写深链用例集。
- **ui 组**：D-2（设置页分区六组 vs PRD 七区）+ D-4（三语键数）→ ui-settings-001 已按实现现状写（七区标题在位口径），裁决后如回写 PRD 则复核该用例 expect。
- 反向缺口 G-1..G-6（AppNotesStore、allow-version 豁免、LAN 回环中继、更新节奏改版、Geofence、手机能力五组开关区）→ 建议下版 PRD 补登记后再补用例，本阶段不写。

## 4. 批次节奏建议

- 批次 1 ✅（t12）：shk + upg + diag（6 用例，audit-matrix --spec 全过，handoff 已交）
- 批次 2 ✅（t11）：perm + cap + 补 shk/upg/diag 剩余 FR（SHK-1/SHK-3、UPG-3/4/5/6/7/8、DIAG-1；21 用例，audit-matrix --spec 全过，handoff 已交）
- 批次 3 ✅（t12）：auto + compat（11 用例，audit-matrix --spec 全过，handoff 已交）
- 批次 4 ✅（t18）：ui + entry + eng + onb（19 新用例，矩阵已登记，全量 audit-matrix exit 0，handoff 已交）
- 每批交付：specs + handoff（id↔FR 映射）→ 队长登记矩阵 → audit-matrix 全绿
