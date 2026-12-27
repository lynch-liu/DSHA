# D-7 · GitHub Releases 交付通道（shell.apk 发布）

> 状态（t2 落地，2026-12-27）：**脚本 + workflow + 本文档已入仓；通道「未启用」——前置条件缺失，如实登记（见 §2）。** 未做任何真实上传。
> 拍板口径：docs/decisions/D-9-decisions-batch.md ④（2026-12-24 用户拍板「选A」）——发布源 = GitHub Releases（跟 DSH-Android 一致），国内可达性为已知风险，不改方案。
> 相关：android/ci/release-shell.ps1（发布驱动）、.github/workflows/release-shell.yml（CI 半段）、android/build.ps1（出包链）。

## 1. 链路

```
android/build.ps1                     本机构建机：clang→kotlinc/d8→aapt2→zip→zipalign→apksigner
  → android/build/shell.apk           签名壳包（当前 debug keystore，alias dsh）
  ┌─ upload-artifact(name=…) ─────────┐  构建机交接（CI 半段，见 §4）
  ▼                                   ▼
release-shell.ps1                     签名闸（apksigner verify）→ sha256 sidecar → 版本说明
  → GitHub Releases                    create release(tag) + 上传 APK + 上传 <asset>.sha256
                                       → GET releases/tags/<tag> 回读校验（2 assets、大小、state）
```

- **签名闸**：上传前必过 `apksigner verify`，不过即失败，不上传（防坏包进 Release）。
- **sha256**：`Get-FileHash -Algorithm SHA256`，sidecar 文件 `<asset>.sha256`（sha256sum 口径：`<hash>␣␣<文件名>`）随 APK 一起上传，Release 页可直接核对。
- **版本说明**：`android/ci/release-notes-template.md`（UTF-8，中文在此不在脚本）渲染成 release body，含 tag/commit/sha256/体积/变更日志（tag 之间 `git log` 自动生成）。

## 2. 前置条件（本机实测，2026-12-27）

| 前置 | 现状 | 缺口 |
|---|---|---|
| GitHub 仓库 | `git remote origin` = `https://gitcode.com/lynch_liu/DSH.git`（仅 gitcode.com）；`GET https://api.github.com/repos/lynch_liu/DSH` → **404** | 仓库不在 GitHub（未建或私有）。启用需：GitHub 上建仓库（`lynch_liu/DSH`）或 `-Repo` 指向已有仓库 |
| 发布 token | 环境无 `GITHUB_TOKEN`/`GH_TOKEN`，无 gh CLI | 启用需：仓库 Settings → Secrets 加 PAT（`contents:write`），CI 用内置 `GITHUB_TOKEN`（`permissions: contents: write` 已声明） |
| tag | 本地无 tag | 启用需：`git tag v0.1.0 && git push origin v0.1.0`（脚本不建 tag，防误发） |

**启用顺序**：① GitHub 建仓库 → ② 加 PAT → ③ 建/推 tag → ④ 本机 dry-run 演练（§3）→ ⑤ `-Upload` 或 workflow dispatch `upload=true`。缺任何一步，脚本/workflow **明确报错退出**，不会伪造上传成功。

## 3. 本机用法（构建机 dry-run → 测试 tag → 上传）

```powershell
# ① dry-run 演练（默认 DryRun，零网络外发；只在本机算 sha256/渲染说明/打印计划）
powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\release-shell.ps1 `
  -Tag v0.1.0-test -Apk android\build\shell.apk

# ② 测试 tag 验证（本地建 tag，演练完整链路；tag 验证后删除）
git tag v0.1.0-test HEAD
# …跑 ①（-Tag v0.1.0-test）→ 核对计划输出 → git tag -d v0.1.0-test

# ③ 真实上传（前置条件齐备后；token 只走 env，不落盘、不回显）
$env:GITHUB_TOKEN = '<PAT>'
git tag v0.1.0 && git push origin v0.1.0
powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\release-shell.ps1 `
  -Tag v0.1.0 -Apk android\build\shell.apk -Upload
```

参数速查：

| 参数 | 含义 |
|---|---|
| `-Tag <name>` | 发布 tag（须已存在；不传则取 `git describe` 最近 tag） |
| `-Repo owner/name` | GitHub 仓库；不传则从 `github.com` remote 解析 |
| `-Apk <path>` | 直接发布已有 APK（跳过构建） |
| `-SkipBuild` | 显式不构建（与 `-Apk` 同用） |
| `-DualAbi` / `-Arm64Only` | 构建时 ABI 口径（默认 arm64-v8a） |
| `-AssetName <name>` | Release 内文件名（默认 `DSHA-shell-<tag>.apk`） |
| `-NotesFile <md>` | 追加到版本说明的额外 markdown |
| `-Prerelease` | 标记 GitHub prerelease |
| `-Upload` | 真实上传（缺省 = dry-run） |
| `-OutDir <dir>` | sidecar/说明/manifest 输出目录（默认 `android/ci/out/`，gitignore） |

产物（均在 `android/ci/out/`，不入库）：`<asset>.sha256`、`release-notes-<tag>.md`、`release-manifest-<tag>.json`（证据：tag/commit/sha256/体积/mode）。

## 4. CI 半段（workflow_dispatch）

`.github/workflows/release-shell.yml`（self-hosted Windows，与 ci-apk-split 同 runner 口径）：

1. **构建机交接**：出包后 `actions/upload-artifact@v4`（`name: shell-apk-release`，`path: android/build/shell.apk`， artifact 内为 `shell.apk`），或直接 `-Apk` 指向现成包。
2. **dispatch**：`workflow_dispatch` 传 `tag`（须已推送）、`artifact`、`upload`（默认 **false = dry-run**）、`prerelease`（默认 true）。
3. **push tag 触发**：`push.tags: v*` 自动带 tag 触发，`upload` 缺省 false（防误发；要自动发需 dispatch 显式 `upload=true`）。
4. workflow 内 `release-shell.ps1 -SkipBuild -Apk release-in/shell.apk`，token 走 Actions 内置 `GITHUB_TOKEN`（`permissions: contents: write`），无需 PAT。

> 注意：构建机工具链（NDK/build-tools/kotlinc）为本机绑定路径，CI 上只能跑「上传半段」；出包半段留在本机构建机（同 android/ci/README §6 口径）。

## 5. 安全口径

- token 只经 env/参数进内存，**不回显、不落盘、不进 manifest**；manifest 只记 `hasToken` 布尔。
- 脚本**不创建 tag**、**不删 tag**；tag 由人显式建并推送。
- 上传后必回读 `GET /releases/tags/<tag>` 校验：2 个 asset 在、大小一致、state=uploaded，不过即失败。
- 当前签名 = debug keystore（正式签名件未就绪，与 android/ci/README §6 同口径）：Release 页已注明「正式签名件待就绪」；正式 keystore 就绪后换 build.ps1 的 keystore 参数即可，链路不变。
- D-7 已知风险（登记不改方案）：GitHub Releases 国内可达性不稳定（拍板口径）；用户侧安装走「浏览器直下 + 手动安装」或 CI 重建口径，不依赖应用商店。

## 6. 本次落地验证（2026-12-27，t2）

- `release-shell.ps1 -Tag v0.1.0-test -Apk android/build/shell.apk`（dry-run，测试 tag 建后即删）**PASS（exit 0）**：签名闸通过；sha256 = `bbf48f008778ab9b5231f7c2f7f8ac12c90ddc4baa5963fb643104ef58efe1c0`（396,928,501 B / 378.54 MB，shell.apk 22:14 重建版）；版本说明 2059 字符渲染落盘（首版 tag → 最近 15 条变更日志）；manifest（mode=dry-run）落盘；计划调用打印；**零外发**。
- 前置条件实测：remote 仅 gitcode.com（GitHub API 探测 `lynch_liu/DSH` → 404）、无 token、gh 缺失 → **通道如实保持「未启用」**，启用清单见 §2。任何前置缺失时脚本/workflow 明确报错退出，不伪造上传成功。
