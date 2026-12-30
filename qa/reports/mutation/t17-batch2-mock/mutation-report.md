# 变异抽检报告 · t17-batch2-mock

- 模式：run（D-QA-7：主机侧/mock 侧，不碰设备）
- 驱动：mock · 生成于 2026-12-30T15:09:47.035Z
- 抽检用例：3 · 变异点：1 · 抓到：1 · 通过率：100.0%

## 逐用例

### ENG-PLUG-001（L3/device，驱动 mock）
- 基线：exit 1 · failed
- 变异 0 · 抓到 0 · 存活 0 · 不可变异 0 · 基线已红跳过 14

### UI-WEB-001（L4/webview，驱动 mock）
- 基线：exit 1 · failed
- 变异 1 · 抓到 1 · 存活 0 · 不可变异 0 · 基线已红跳过 7
  - ✓ s3 console_errors：0 → 1（变异后 actual=0 ok=false）

### CAPBRIDGE-001（L2/bridge，驱动 mock）
- 基线：exit 1 · failed
- 变异 0 · 抓到 0 · 存活 0 · 不可变异 0 · 基线已红跳过 4

## 判定
全部变异被抓到：抽检用例在变异语义下有效（M7 通过率 100%）。
