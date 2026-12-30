# QA-T4b 交接：FR-ONB-2 资产用例补写（onb-assets-001）

- 完成时间：2026-12-30 22:00 · 写域：`repo/qa/specs/onb/onb-assets-001.yml`（新增）+ 本笔记
- 上游：QA-T4（t3，闭环切片 5 FR 用例）+ D-QA-4（队长签收口径：矩阵登记待本任务完成后一次性登记，登记后 audit-matrix 转绿 orphan_fr=0）
- 下游：队长（矩阵登记，R9）· QA-T5/T6（主机侧 L1 驱动按本口径实现）

## ① id ↔ FR 映射（供队长登记矩阵；本任务不写矩阵 JSON）

| 用例 id | 文件 | FR | layer / surface | 步数 |
|---|---|---|---|---|
| ONB-ASSETS-001 | `specs/onb/onb-assets-001.yml` | FR-ONB-2 | L1 / engine | 6 |

矩阵登记建议（R9，队长执行，与 t3 交接笔记合并一次性登记）：
- `specs` 表新增 ONB-ASSETS-001（status=active，last_run/evidence=null）。
- `frs` 表：FR-ONB-2 条目**当前矩阵骨架未收**（阶段 0 只收 5 条，FR-ONB-2 不在内）——需先补 FR-ONB-2 行（title 建议：内嵌 Node 运行时 + dsh 引擎，壳更新自带新出厂包；status=active），cases=[ONB-ASSETS-001]。
- 与 t3 的 6 条合并登记后：FR-ONB-1→[ONB-FIRST-001]、FR-ONB-2→[ONB-ASSETS-001]、FR-UI-1→[UI-WEB-001]、FR-UI-3→[UI-SET-001]（EX-SET-001 矩阵条目删除，文件留作 schema 冒烟样例）、FR-ENTRY-1→[ENTRY-NATIVE-001, ENTRY-WEB-001]、FR-ENG-2→[ENG-PLUG-001] → audit-matrix 应 orphan_fr=0 转绿。

## ② 验证记录（commandsRun）

1. `node repo/qa/tools/audit-matrix.mjs --spec repo/qa/specs/onb/onb-assets-001.yml` → **`[schema 通过]`**（id=ONB-ASSETS-001，layer=L1，surface=engine，6 步），exit=1 全来自矩阵审计段（orphan_fr=4 = t3 六条 + 本条均未登记矩阵的预期态，登记后转绿），非 schema 失败。

## ③ 口径与证据依据（供驱动实现）

- **资产路径（代码/证据核对）**：出厂引擎载荷 = `assets/engine/engine.zip`（android/README.md:30，EngineInstaller 首启解压源）；原生库走 `lib/<abi>/libnode.so`（D3-EMBED：libnode 不进 engine.zip，PRD Android 14+ 禁止 dlopen 未随 APK 分发的 .so）；`libc++_shared.so` 必须随原生库通道内嵌（R4 硬规范，libnode DT_NEEDED 拉起）。
- **双 ABI**：arm64-v8a + x86_64（用户拍板 m01236/t21：双 ABI 同进首发 APK；U-3=C AAB per-abi split stored，android/ci/out 双 split 各自只带本 ABI）。用例断言 abi_count=2 + 两 ABI 各在位 + ELF 机器字长（aarch64 / x86-64）可机检。
- **版本不硬编码（任务口径）**：engine.zip 尺寸只设下限 sanity（size_min=1,000,000，真实件 24MB~252MB 量级）；sha256 从**当次**装配清单读（apk-embed-manifest.json / engine manifest），用例不写死任何版本哈希。
- **壳更新联动可机检子集**：s5 取「apk_sha_recorded + engine_zip_sha_in_apk_manifest + engine_sha_matches_apk_fingerprint」三项——APK 指纹口径 = `apk-embed-<engine.zip sha256 前 16>`（D3-EMBED apk-embed-manifest.json），即新 APK → engine.zip sha 记录联动可机检；不做「新 sha 必须 ≠ 旧 sha」这类跨构建断言（同版重跑确定性字节一致，会误红）。
- **执行面**：主机侧 L1/engine 解包（unzip -l APK 查条目，不落设备），故 device 字段缺省（schema：缺省=两者皆可；本用例与设备无关）。
- **§6 口径**：判定全走结构化 assert（R3），shot（s6）仅取证（unzip -l 输出摘录截图，非判定）。

## ④ 遗留 / 风险

- 用例 params/expect 键为驱动契约新词（apk_source / apk_engine_zip_present 等），schema 的 expect 为自由对象（additionalProperties 未锁），校验通过；QA-T5/T6 主机侧驱动需按本笔记③实现这些键，未实现的键按 R6 如实报驱动缺口。
- 真机 `extractNativeLibs=true` 实测 libnode.so 落盘 `lib/arm64/`（ROM 目录名口径差异，DEVICE-CHECKLIST RUN-ORDER §B）——本用例只验 APK 内条目，不涉及设备解包目录命名，无此风险。
