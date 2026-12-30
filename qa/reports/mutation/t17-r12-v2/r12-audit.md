# R12 真机优先审计 · t17-r12-v2

- 真机专属用例（device=["real"]）：7 条
- 顶替违规：0 · 口径漂移：17 · 生成于 2026-12-30T15:12:59.594Z

## 真机专属用例清单

- ONB-FIRST-001（L5，FR-ONB-1）：real/failed，real/failed，real/failed
- UPGCHECK-001（L5，FR-UPG-1）：从未执行（无顶替，但真机验证欠账——R12 关注项）
- SHKADB-001（L5，FR-SHK-3）：从未执行（无顶替，但真机验证欠账——R12 关注项）
- UPGCOMPAT-001（L5，FR-UPG-4）：从未执行（无顶替，但真机验证欠账——R12 关注项）
- AUTOCHARGE-001（L5，FR-AUTO-4）：从未执行（无顶替，但真机验证欠账——R12 关注项）
- AUTOAGENT-001（L5，FR-AUTO-6）：从未执行（无顶替，但真机验证欠账——R12 关注项）
- UI-RU-001（L5，FR-UI-6）：从未执行（无顶替，但真机验证欠账——R12 关注项）
,## 顶替违规（R12）,,无——真机专属用例未被模拟器结果顶替。
,## 口径漂移（spec device 字段 vs 矩阵）,,- ⚠ ONB-ASSETS-001：spec 未声明 device 字段（矩阵：["emulator","real"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ UI-SET-001：矩阵有条目但 specs/ 下未找到对应文件,- ⚠ ENG-PLUG-001：矩阵有条目但 specs/ 下未找到对应文件,- ⚠ UPGSIGN-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ CAPBRIDGE-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ CAPTOOLS-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ UPGROLL-001：spec 未声明 device 字段（矩阵：["emulator","real"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ UPGCACHE-001：spec 未声明 device 字段（矩阵：["emulator","real"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ UPGINDEP-001：spec 未声明 device 字段（矩阵：["emulator","real"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ UPGJOURNAL-001：spec 未声明 device 字段（矩阵：["emulator","real"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ AUTOTRIG-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ AUTOSTEPS-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ COMPATGUARD-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ UI-LANG-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ ENG-RUNTIME-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ ENG-OTA-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）,- ⚠ ENG-PTY-001：spec 未声明 device 字段（矩阵：["host-engine"]）——驱动选择靠 CLI --device，口径以矩阵为准（建议 spec 补 device 字段）
