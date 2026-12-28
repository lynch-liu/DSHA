# android/ci · split per-abi 双包 CI 重建通道（t37，U-3=C 落地）

用户拍板 **U-3 走 CI 重建**（repo@af8ec65 D-9）：首发按 **AAB per-abi split** 出双包，
每个 split 只带自己 ABI 的 `lib/`（libnode.so STORED + 16KB 对齐）+ ABI 无关的
`assets/engine/` 载荷，单包体积进 PRD ≤180MB 软线。本目录是这条通道的**驱动 + 校验 + 文档**。

## 1. 链路

```
engine.zip（T102 定版，24,108,644 B，sha 22ada28d…）
  + bin/dsh.mjs + closure-extra.zip（t10 delta 13,313 文件，21.3MB）
  + lib/<abi>/（libnode.so.stripped STORED + libc++_shared.so + bridge + logshim）
  → spike/tools/t103-split/build.ps1（t43/t53/t63 设备验证过的装机路径）
      staging → clang(bridge/logshim) → javac+d8 → aapt2 link
      → zip_stored.py（.so STORED，PowerShell 静默丢压缩级的坑）→ zipalign -f -P 16 4
      → apksigner sign → split-<abi>.apk + split-<abi>-accounting.json
  → android/ci/verify-split-apk.ps1（G1 签名 / G2 zip 结构+payload sha / G3 体积账）
```

CI 驱动：`build-split.ps1`（双 ABI 循环）→ `verify-split-apk.ps1`（门禁）→ 报告落
`android/ci/out/`（`ci-accounts.json`、`ci-report-<abi>.json`、构建日志）。

## 2. t37 对 t103-split 的改动（additive，默认值保持 t43/t53/t63 行为）

| 参数 | 作用 | 为什么 |
|---|---|---|
| `-LibnodeDir <dir>` | libnode.so 源覆盖 | CI 用 `engine/prebuilts/<abi>/libnode.so.stripped`（arm64 112.2MB / x64 116.9MB）替代 t10 载荷里的未 strip 版（t43 包 190MB 的主因） |
| `-ClosureTree <dir>` | closure-extra 拷贝源覆盖 | r4-runner/dist/engine 的 node_modules 已被清理（t43 曾从这里拷 13,311 文件）；改用 t10 定稿 delta 暂存 `out/t10/inputs/closure-extra/node_modules`（13,313 文件） |
| `-Out <dir>` | 产物目录覆盖 | CI 写 `android/ci/out/`，不覆盖 `spike/evidence/T103-split` 已提交证据 |

三个参数缺省 = 原行为，t43/t53/t63 可复现性不变。

## 3. 校验门禁（verify-split-apk.ps1）

| 门禁 | 检查 | 失败即 |
|---|---|---|
| G1 签名 | `apksigner verify --print-certs` exit 0 | FAIL |
| G2 zip 结构 | `zip_audit.py`：条目名正斜杠；`lib/` 只含本 ABI；全部 `.so` STORED；libnode.so 数据偏移 16KB 对齐；engine.zip / libnode.so 条目 sha256 == accounting | FAIL |
| G3 体积账 | 软线 180MB / 触发线 220MB；超软线记 `soft_exceeded`，超触发记 `trigger`（报告如实标注，不阻断构建） | 报告标注 |

## 4. 本地运行（Windows，本机工具链）

```powershell
# 双包构建（~10 分钟：clang ×2 + 13k 文件暂存 + 双 zip）
powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\build-split.ps1
# 校验
powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\verify-split-apk.ps1
```

依赖：JDK 21（`C:\Users\ishan\tools\jdk21`）、build-tools 37.0.0、platform android-37.2、
NDK r30（`C:\Android\ndk`）、Python 3.12、Git Bash PATH（`C:\Program Files\Git\usr\bin`）。

## 5. GitHub Actions（骨架，self-hosted Windows runner）

`.github/workflows/ci-apk-split.yml`：workflow_dispatch 触发，checkout 后直接调上面两个
脚本。**ubiquitous ubuntu runner 不可用**——工具链（kotlinc/javac、NDK r30、build-tools 37、
Python 3.12）都是本机路径，须 self-hosted Windows runner；骨架如实标注，未在 GH 上实跑。

**t3 更新（2026-12-25）**：① workflow 增补 `repo_root` dispatch 输入（默认 `github.workspace`
干净 checkout；同机演练传 `C:\LOCAL\DSHA\repo` 读活树）；② `shell: pwsh` 改为 `shell: powershell`
（Windows PowerShell 5.1，与脚本 ASCII-only 口径一致，免 runner 装 pwsh 7）；③ 新增工具链 +
构建输入预检步（fail-fast）。装机需求清单与首次运行计划（待用户确认远程权限后执行）：
[docs/ci-runner-windows.md](../docs/ci-runner-windows.md)。

## 6. 已知边界（诚实标注）

- **装机验证不在本卡门禁内**：t63 实测 `build.ps1` 直出 x64 包 install 失败
  （INSTALL_PARSE_FAILED_NO_CERTIFICATES，swap 壳法可装，根因疑似 zipalign -P 16 对大
  STORED libnode 的 data offset 处理或 apksigner v3 块位置，根治未做）；arm64 split
  （t43）装机 Success。本卡门禁 = 签名/结构/sha/体积（任务书口径），装机复验归 t30。
- **payload 与 t43 设备验证包不同**：libnode 由未 strip 换 strip 版（体积收益即本卡目的），
  装机前需 t30 复跑确认。
- **签名 = debug keystore**（alias dsh / pass android），正式签名件待壳层 keystore 就绪
  （与 t27 同口径）。

## 7. 体积账（本卡实跑填）

| split | APK bytes | MB | libnode.so stored | engine.zip | 状态 |
|---|---|---|---|---|---|
| arm64-v8a | 163,927,011 | 156.3 | 112,194,968 raw / brotli 31,829,748 (t14) | 24,108,644 | PASS，<180MB 软线 |
| x86_64 | 168,207,319 | 160.4 | 116,864,568 raw / brotli 33,833,546 (t12) | 24,108,644 | PASS，<180MB 软线 |

- 双 split 各自只带本 ABI 的 libnode.so（U-3=C 双包口径）；两包均 <180MB 软线（arm64 余 8.9%、x64 余 6.6%），距 220MB 触发线分别低 34.2% / 30.8%。
- x86_64 包比 arm64 包大 4,280,308 B（4.08 MiB），与 t9/t12 记录的 x64 libnode strip 后比 arm64 大 4.67MB raw 的口径一致（APK 内 brotli 压缩后差异缩小）。
- 与 t43 未 strip 口径对比：arm64 split 190,436,323 B → strip 后 163,927,011 B，省 26.5MB（-13.9%）；x64 split 173,282,263 B → 168,207,319 B，省 5.1MB（-2.9%）。

## 8. D-7 发布通道（t2，2026-12-27 落地）

壳包（`android/build/shell.apk`，build.ps1 产物）的 **GitHub Releases** 发布通道 =
`release-shell.ps1`（签名闸 → sha256 sidecar → 版本说明 → GitHub REST 上传 + 回读校验，
默认 dry-run）+ `.github/workflows/release-shell.yml`（CI 半段）。用法、前置条件
（仓库/token/tag）与启用顺序见 [docs/RELEASE-D7-GITHUB.md](../docs/RELEASE-D7-GITHUB.md)。
2026-12-28 仓库整体迁移到 GitHub（`github.com/lynch-liu/DSHA`，gitcode 退役），通道随迁
回 GitHub；当前缺 PAT（`GITHUB_TOKEN`）与 tag，通道如实保持「未启用」。
