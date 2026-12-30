# 变异抽检报告 · t17-batch1-host

- 模式：run（D-QA-7：主机侧/mock 侧，不碰设备）
- 驱动：host-engine · 生成于 2026-12-30T15:07:58.215Z
- 抽检用例：4 · 变异点：18 · 抓到：18 · 通过率：100.0%

## 逐用例

### ONB-ASSETS-001（L1/engine，驱动 host-engine）
- 基线：exit 1 · failed
- 变异 6 · 抓到 6 · 存活 0 · 不可变异 5 · 基线已红跳过 2
  - ✓ s2 engine_zip_size_min：1000000 → 358154496（变异后 actual=358154495 ok=false）
  - ✓ s2 engine_zip_sha_recorded：true → false（变异后 actual=true ok=true）
  - ✓ s3 libnode_abi_count：2 → 3（变异后 actual=2 ok=false）
  - ✓ s3 libnode_arm64_elf_machine："aarch64" → "aarch64_MUTATED"（变异后 actual="aarch64" ok=false）
  - ✓ s5 apk_sha_recorded：true → false（变异后 actual=true ok=true）
  - ✓ s5 engine_zip_sha_in_apk_manifest：true → false（变异后 actual=true ok=true）

### UPGSIGN-001（L1/engine，驱动 host-engine）
- 基线：exit 0 · passed
- 变异 7 · 抓到 7 · 存活 0 · 不可变异 0 · 基线已红跳过 0
  - ✓ s2 rejected：true → false（变异后 actual=true ok=false）
  - ✓ s2 reject_reason："sha256_mismatch" → "sha256_mismatch_MUTATED"（变异后 actual="sha256_mismatch" ok=false）
  - ✓ s2 current_unchanged：true → false（变异后 actual=true ok=false）
  - ✓ s2 bad_files_removed：true → false（变异后 actual=true ok=false）
  - ✓ s4 rejected：true → false（变异后 actual=true ok=false）
  - ✓ s4 reject_reason："signature_invalid" → "signature_invalid_MUTATED"（变异后 actual="signature_invalid" ok=false）
  - ✓ s4 current_unchanged：true → false（变异后 actual=true ok=false）

### UPGINDEP-001（L1/engine，驱动 host-engine）
- 基线：exit 0 · passed
- 变异 5 · 抓到 5 · 存活 0 · 不可变异 0 · 基线已红跳过 0
  - ✓ s2 blocked：true → false（变异后 actual=true ok=false）
  - ✓ s2 block_reason："min_shell_version_code" → "min_shell_version_code_MUTATED"（变异后 actual="min_shell_version_code" ok=false）
  - ✓ s2 no_silent_downgrade：true → false（变异后 actual=true ok=false）
  - ✓ s3 apk_update_independent：true → false（变异后 actual=true ok=false）
  - ✓ s3 engine_update_independent：true → false（变异后 actual=true ok=false）

### COMPATGUARD-001（L1/engine，驱动 host-engine）
- 基线：exit 0 · passed
- 变异 0 · 抓到 0 · 存活 0 · 不可变异 0 · 基线已红跳过 5

## 判定
全部变异被抓到：抽检用例在变异语义下有效（M7 通过率 100%）。
