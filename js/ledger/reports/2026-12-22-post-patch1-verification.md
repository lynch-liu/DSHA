# PATCH-1 · 0.3.0-rc.4 补丁门真实验证记录

- 日期：2026-12-22（Asia/Shanghai）
- 工作目录：`repo/`
- 执行命令：

```bash
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --offline --write-report
```

- 结果：**退出码 0**。原样报告 [`2026-12-22-post-patch1-engine-upgrade-report.json`](2026-12-22-post-patch1-engine-upgrade-report.json) / [`.md`](2026-12-22-post-patch1-engine-upgrade-report.md)；JSON `ok:true`、`candidate:"0.3.0-rc.4"`、`base:"0.2.2-rc.5"`。
- 工具真实执行了包 staging、16 个启用补丁的 `patch --dry-run` 和实际串行 apply，再判定指南；并非空目录 vacuous PASS。

```text
PASS  candidate=0.3.0-rc.4 applies=16 drift=0 broken=[] known=[] retired=7 指南缺判定=0
```

| 结果类别 | 数量 | 文件 |
|---|---:|---|
| applies | 16 | 01, 02, 06, 09, 12, 13, 14, 15, 16, 17, 18, 19, 20, 22, 23, 24 |
| drift | 0 | — |
| broken / known-broken | 0 / 0 | —；`expectedFailures` 为空，没有把失败登记成已知来换 PASS |
| retired | 7 | 04、05（原文保留且 config `disposition:"disposed"`）、07、10、11、21、25（`keep:false` 退役原文） |

## 移植来源

- 抓取时间 2026-12-22；上游 GitHub `jackwener/DSH-Android` 默认分支实际 HEAD = `f826020a4c927929e5b93594d925d886f879c418`。工作区 `js/patches/` 实有 23 个 `.patch`，与台账 23 条一致。16 个生成的启用补丁尾注均含此 `Upstream-Commit`、同名 `Upstream-Path` 与 `Port-Note`，采用 `git format-patch` 邮件格式。
- 实查上游 tag `v0.3.11` = `69ebd40d1d1d1d9760eaf7e1ee8b94a1e1ac95a7`，其补丁目录没有 23–25、另有 08；任务简述的「v0.3.11 25 条」与实际快照不符，故按实际抓取 HEAD 及 T002 配置的 23 条交付并在 README 披露，不伪写来源。
- 04/05 及 5 个项目退役文件的原始字节与抓取上游同名文件一致；04/05 在 rc4 已无旧挂点，只作溯源不应用。13/19 为 rc4 语义重锚/重写，说明与验证边界见 `js/patches/README.md`。

归档的 7 个停用补丁均以 `git cat-file blob f826020a4c927929e5b93594d925d886f879c418:js/patches/<文件名>` 的原始 LF 字节落盘（未采用 Windows autocrlf 转换后的工作区字节）；入仓文件以 `git hash-object --no-filters` 计算即等于上游 blob：

| 原始上游补丁（`keep:false`） | 上游 / 入仓 blob |
|---|---|
| `04-shell-system-bin-sh.patch` | `029cab63a225b631bb683a5ab9575ba82a50756c` |
| `05-hardlink-copy-fallback.patch` | `3e9b3c9f0e63b693d165363d6867698361d9a87b` |
| `07-android-profile-template.patch` | `ab81f0f0f620aeb2a2456be502c0eebaf20063b0` |
| `10-sdk-extension-methods.patch` | `b848586c523aee3119f07943a19f810287045f45` |
| `11-sdk-prompt-time-zone.patch` | `14cae22019ba07a2dd3e7ec70bc9988a6891c953` |
| `21-sdk-prompt-steer.patch` | `601ef631c88b538bfe966657756d424891f14ab0` |
| `25-sdk-query-plugin-commands.patch` | `4e0d5910b7a4aabe773796ee5fbd92963fc6c9a1` |

## 除了 hunk 匹配之外的产物核对

台账 apply 后，staging 中由启用补丁实际改写的文件共 11 个。以 `git hash-object --no-filters` 对比移植提交树（等价于“先按 rc4 真实源码移植，再生成补丁”的产物）的 blob，11/11 全等，包括 CRLF vendored 文件的字节；逐个 `node --check` 也通过。完整路径、字节数、SHA-256、实际/期望 git blob 和检查结果见 [`2026-12-22-post-patch1-artifact-hashes.json`](2026-12-22-post-patch1-artifact-hashes.json)（`allMatch:true`）。

| 补丁 | 实际改写产物（staging 相对路径） | git blob（全等） |
|---|---|---|
| 01 | `@deepseek-ai/node-addon-system/lib/flock.js` | `970d562369934c7f4be68a8b80f892ea8cc003bf` |
| 02 | `node-addon-require-builtin/lib/index.js` | `129baf2a7d492cacd81cc831164ca83258d617a8` |
| 06 | `@deepseek-ai/dsh-util-ripgrep/lib/index.js` | `9118d4728792e287572fb48b4b5c713fee4360a2` |
| 09 | `sharp/dist/sharp.cjs` | `b41a84492bbbd077ddba04fa8b4d268949715c2e` |
| 12 | `@deepseek-ai/dsh-spill-local/lib/index.js` | `7adbba97703843d428e9cc9d740547a155a5017d` |
| 13 | `@deepseek-ai/dsh-attachment-local/lib/index.js` | `a8c15100a12d3948c9e73d67eaa14eb2144a6e33` |
| 14 → 24（lite 侧累积） | `@snnh/dsh-llm-service-lite/lib/index.js` | `4876aa2cb8b6779ae8bf8d374924351a863a7b13` |
| 15 → 24（proxy 侧累积） | `@deepseek-ai/dsh-http-proxy/lib/index.js` | `e046c0cfc7b13f3fa7256d9ae5b8d932a470b6f8` |
| 19 | `@deepseek-ai/dsh-commands/lib/index.js` | `3ecd4866f02e8a8d42cfaa499baf3f83e7c1e2d6` |
| 19 | `@deepseek-ai/dsh-tools/lib/index.js` | `36b5d4a8a061b799f30ebc5232552ea7514ee0b3` |
| 20 | `@deepseek-ai/dsh-plugin-market/lib/index.js` | `5eb8ea96c27d286186f697d0e170c5fcfc0a0da4` |

## 工具修复与复现说明

- 首次真实运行暴露了 Git-for-Windows GNU patch 的文本模式问题：标准 `git format-patch` 对 CRLF vendored lite 生成的 hunk 带 `\r`，默认 `patch` 报 `Hunk #N FAILED ... (different line endings)`；`patch --binary --dry-run` 对同一补丁/文件成功。已在 `repo/tools/dsh-upgrade-ledger.mjs` 的 dry-run 与实际 apply 两处加 `--binary`，随后真实台账 PASS，没有改判定或用 `expectedFailures` 掩盖。
- `tar` 必须解析到能处理 Windows 盘符的 `C:\Windows\System32\tar.exe`；不要把 Git `usr/bin` 的 GNU tar 放在 System32 前面。本机把 Git `usr/bin`（提供 patch）排在 System32 后即复现。
- 验证边界：rc4 vendored 构建产物的补丁应用及产物全等已实测；未做真实 Android 设备/APK 的行为矩阵，不把台账 PASS 表述为所有上游安卓能力已在真机通过。
