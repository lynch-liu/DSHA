# M1-GAPS · M1 剩余缺口重算（以仓内证据为准）

> 执行：ledger3（队内 t20，attempt 3e6c6968）· 2026-12-23 · HEAD `eb21d3c`
> 依据：`BOARD-CHECK/README.md` 对账结果 + team.json（只读）+ git 实测。**不采信看板自述**；在飞件（未提交）不算完成证据。
> 状态口径：【已可满足（静态/文档）/ 需真机 / 需用户拍板 / 在飞】。

## 1. S-1..S-6 出口重算

| 项 | 看板 §2.3 判定 | 仓内证据（commit + 文件:行） | 重算状态 | 说明 |
|---|---|---|---|---|
| **S-1 前端×WebView** | ❌ | S-1a ✅3683829（`spike/evidence/S-1a/README.md`，dist 工作树构建）；t6 ✅1637829（`spike/evidence/S-1/webview-smoke/README.md`，mock 引擎冒烟）；`spike/S-1-result.md` 不存在 | **需真机/模拟器**（在飞 t23） | 静态与 mock 链路已满足；真引擎 × WebView 主链路未实测。t23（native1）在飞：`spike/tools/s1-apk-form/` + `spike/evidence/S-1/apk-form/`（未提交，含 engine.zip 24,108,644 B 的 APK 形态取证）——**在飞，不算完成证据** |
| **S-2 bionic 起引擎** | ❌ | EMU-1 ✅30317ac（模拟器 Go，README L318 §8 事故记录）；t17 ✅9fc18f3（状态①：arm64 libnode 就位，`spike/evidence/R4-PROBE/README.md`）；t5 ✅1e0e26a（x86_64 libnode + 双 ABI） | **需真机** | 模拟器已 Go；arm64 真机未跑（R4-B 缺口）。S-2 模板 ✅082b299（`spike/evidence/S-2/README.md` 309 行）待真机回填 |
| **S-3 host 能力面** | ❌ | S-3-PREP ✅441dbd6 + f4c80f8（`spike/evidence/S-3-prep/README.md`，153 行，静态推导完成）；S-3 模板 ✅082b299 | **需真机** | 静态推导已可满足；禁用清单真机复核未跑（`spike/S-3-result.md` 不存在） |
| **S-4 性能基线** | ❌ | t11 ✅eb01861（`spike/evidence/S-4/README.md` 242 行模板） | **需真机** | 模板在仓；桥耗时/启动耗时真机未测 |
| **S-5 权限深链** | ❌ | t12 ✅e1142f8 + dcbdd29（`spike/evidence/S-5/README.md` 250 行模板，14 项预填） | **需真机** | 模板在仓；`dshdroid://` + 14 项权限真机未跑 |
| **S-6 体积内存** | ◐ | t14 ✅69f0069（`spike/evidence/T103-size-accounting/{README.md,account.md}`，体积数据在仓）；t22 ✅9d5d721（`U-3-decision.md` 34 行，三选项呈报） | **需真机 + 需用户拍板** | 体积静态数据已可满足；内存三档 RSS、弱网进度 UI、3 档机真机未测；**阈值口径冲突（手册 ≤120MB vs PRD ≤180MB/>220MB）待 D-3/U-3 用户拍板** |

**S 整体出口**：真机/模拟器实测 0/6（S-2 模拟器已 Go，但 arm64 真机未跑，不满足 arm64 必测口径）；静态/模板侧 6/6 已就位。

## 2. R4/R5/R7 重算

| 项 | 看板 §六 | 仓内证据 | 重算状态 |
|---|---|---|---|
| **R4 libnode 产物** | t5 ✅ + t17 ✅状态① + 「arm64 真机未跑」 | t5 ✅1e0e26a（x86_64 + 双 ABI 证据在仓）；t17 ✅9fc18f3（arm64 libnode 就位，`spike/evidence/R4-PROBE/`） | **需真机**（arm64 真机 hello-node/引擎未跑） |
| **R5 权限页三 ROM** | ❌ 未验 | 原型已确认（用户 2026-12-22）；`docs/proto-DSH-Mobile-壳层原型.html` 在仓 | **需真机**（MIUI/ColorOS/OriginOS 实机未验） |
| **R7 桥往返 P50≤15ms** | ❌ 未测 | 无实测数据（`spike/evidence/S-4/` 仅模板） | **需真机** |

## 3. U-2/U-3/U-4 重算

| 项 | 看板 §七 | 仓内证据 | 重算状态 |
|---|---|---|---|
| **U-1 补丁池盘点** | ✅ 已闭环 | `repo/js/ledger/dsh-ledger.config.json`（83 条判定）；t16 ✅9f1f000（`spike/evidence/AUDIT-refs/` 419 行） | **已可满足** |
| **U-2 needs-work 复扫** | 🔲 待办（docs2） | 台账 83 条判定在仓；AUDIT-refs 已覆盖文档引用侧 | **已可满足**（静态复扫即可，docs2 归口执行） |
| **U-3 体积拍板** | 🔲 待拍 | t14 ✅69f0069 + t22 ✅9d5d721（`T103-size-accounting/U-3-decision.md`：双 ABI legacy-deflate 115.4–117.4 MB 同时入 220/180 两线） | **需用户拍板**（数据齐备，口径冲突未裁） |
| **U-4 桥耗时拍板** | 🔲 待拍 | 无实测数据（S-4 模板在仓） | **需用户拍板**（先需真机实测才有拍板输入） |

## 4. 派生结论

1. **M1 的真机依赖面**：S-1/S-2/S-3/S-4/S-5 全部需真机（或模拟器 + arm64 真机补测）；R4/R5/R7 需真机。模拟器（EMU-1/EMU-17）已覆盖 S-2 的 x86_64 链路，arm64 真机仍是唯一硬缺口。
2. **静态侧已全部就位**：S-1a/t6（mock）、S-3-PREP、T101/T102 草案、S-4/S-5/S-6 模板、补丁池盘点——无剩余静态工作（U-2 复扫为 docs2 轻量执行项）。
3. **在飞（不算完成）**：t23 S-1 APK 形态（native1，`spike/tools/s1-apk-form/` + `spike/evidence/S-1/apk-form/` 未提交）；`spike/tools/assemble-engine-flat.py`（M +73/−6，另一线）。
4. **拍板队列（按紧迫度）**：U-3（体积口径，数据已齐）→ U-4（桥耗时，待 S-4 实测）→ D-3/D-6（依赖 U-3/U-4）。
5. **看板同步项**（本件不改看板，呈 captain）：§1 过时 10 条 + 冗余 1 条，详见 `BOARD-CHECK/README.md §4/§5`；其中 L239「HEAD 680f434」应改 eb21d3c、L160 标题时间戳应同步 10:39。
