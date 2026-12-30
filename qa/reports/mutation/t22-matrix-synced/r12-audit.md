# R12 真机优先审计 · t22-matrix-synced

- 真机专属用例（device=["real"]）：7 条
- 顶替违规：0 · 口径漂移：9 · 生成于 2026-12-30T15:50:21.770Z

## 真机专属用例清单

- ONB-FIRST-001（L5，FR-ONB-1）：real/failed，real/failed，real/failed，real/failed，real/failed，real/failed，real/failed
- UPGCHECK-001（L5，FR-UPG-1）：从未执行（无顶替，但真机验证欠账——R12 关注项）
- SHKADB-001（L5，FR-SHK-3）：real/failed
- UPGCOMPAT-001（L5，FR-UPG-4）：real/failed
- AUTOCHARGE-001（L5，FR-AUTO-4）：real/failed
- AUTOAGENT-001（L5，FR-AUTO-6）：real/failed
- UI-RU-001（L5，FR-UI-6）：从未执行（无顶替，但真机验证欠账——R12 关注项）
,## 顶替违规（R12）,,无——真机专属用例未被模拟器结果顶替。
,## 口径漂移（spec device 字段 vs 矩阵）,,- ⚠ UPGSIGN-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"],- ⚠ CAPBRIDGE-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"],- ⚠ CAPTOOLS-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"],- ⚠ AUTOTRIG-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"],- ⚠ AUTOSTEPS-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"],- ⚠ UI-LANG-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"],- ⚠ ENG-RUNTIME-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"],- ⚠ ENG-OTA-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"],- ⚠ ENG-PTY-001：spec device=["emulator","real"] ≠ 矩阵 ["host-engine"]
