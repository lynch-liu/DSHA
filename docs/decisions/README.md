# ADR 架构决策记录索引（docs/decisions/）

> 本目录记录 DSHA 历史上所有重要的架构与产品拍板（ADR = Architecture Decision Record）。
> 原则：**只追加、不删改历史文件**；若新决策取代旧决策，在本索引表和对应新决策中注明取代关系。

| 编号 | 文件 | 决策主题 | 状态 | 备注 |
| --- | --- | --- | --- | --- |
| D-3 | [`D-3-engine-delivery.md`](D-3-engine-delivery.md) | 首发引擎内嵌 APK（选 A，首启不联网下载） | ✅ 生效 | 后续升级仍走纯 JS OTA |
| D-8 | [`D-8-naming-and-goals.md`](D-8-naming-and-goals.md) | 项目/App 名统一为 `DSHA`；保留技术标识 `dsh-mobile`；登记 Shizuku/无障碍/后台保活目标 | ✅ 生效 | — |
| D-9 | [`D-9-decisions-batch.md`](D-9-decisions-batch.md) | 内存红线功能优先（A）、`android-settings` 进首发、D-6 远端/终端保留、GitHub Releases（D-7）、CI 重建 | ✅ 生效 | — |
| D-10 | [`D-10-compat-floor-and-m2-revision.md`](D-10-compat-floor-and-m2-revision.md) | M2 拆分为 M2a/M2b；追认 Android 12 下限 | ⚠️ 部分取代 | **兼容下限（API 31）已被 D-11 取代为 API 34**；M2 拆分口径历史保留 |
| D-11 | [`D-11-min-sdk34-and-lan-access.md`](D-11-min-sdk34-and-lan-access.md) | `minSdk` 抬至 Android 14（API 34）、局域网访问正式化（默认关+token）、开机自启开关放权限页 | ✅ 生效 | 取代 D-4 与 D-10 兼容下限 |
| D-12 | [`D-12-linker64-exec-bypass.md`](D-12-linker64-exec-bypass.md) | 维持 `targetSdk 36`，新增 `linker64` 穿墙通道（M4.1） | ✅ 生效 | 不改变引擎进程内托管架构 |
| D-13 | [`D-13-external-home-documents-dsha.md`](D-13-external-home-documents-dsha.md) | 锁定外置 `HOME` 为 `Documents/DSHA/`（动静分离混合存储架构） | ✅ 生效 | 关闭开放项 `O-4` |

> 注：早期 `D-1`/`D-2`/`D-4`–`D-7` 的摘要散见于归档文档 [`../archive/PRD-DSH-WebUI-Android.md`](../archive/PRD-DSH-WebUI-Android.md) 与 [`../archive/M1-readiness.md`](../archive/M1-readiness.md)（其中 `D-4` 已被 `D-11` 取代）。
