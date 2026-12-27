# D-7 · GitCode Releases 交付通道（shell.apk 发布）

> 状态（2026-12-28 重写）：**脚本已改造为 GitCode Releases（Gitee 兼容 API v5）；dry-run PASS（exit 0）；通道「未启用」——前置条件缺失，如实登记（见 §2）。** 未做任何真实上传。
> 拍板口径变更：D-9 原拍板「GitHub Releases」（国内可达性风险已知）；2026-12-28 用户决定改为 **GitCode Releases**（仓库本就在 gitcode.com，免建 GitHub）。`.github/workflows/release-shell.yml` 已随决策移除，CI 半段暂缺（gitcode GiteeGo 流水线以后另接）。
> 相关：android/ci/release-shell.ps1（发布驱动，GitCode 版）、android/build.ps1（出包链）。

## 1. 链路

```
android/build.ps1                     本机构建机：clang→kotlinc/d8→aapt2→zip→zipalign→apksigner
  → android/build/shell.apk           签名壳包（当前 debug keystore，alias dsh）
  ▼
release-shell.ps1                     签名闸（apksigner verify）→ sha256 sidecar → 版本说明
  → GitCode Releases                  create release(tag) + multipart 上传 APK + 上传 <asset>.sha256
                                      → GET releases/tags/<tag> 回读校验（2 assets、大小）
```

- **签名闸**：上传前必过 `apksigner verify`，不过即失败，不上传（防坏包进 Release）。
- **sha256**：`Get-FileHash -Algorithm SHA256`，sidecar 文件 `<asset>.sha256`（sha256sum 口径：`<hash>␣␣<文件名>`）随 APK 一起上传，Release 页可直接核对。
- **版本说明**：`android/ci/release-notes-template.md`（UTF-8，中文在此不在脚本）渲染成 release body，含 tag/commit/sha256/体积/变更日志（tag 之间 `git log` 自动生成）。
- **上传实现**：GitCode/Gitee API v5 的 attachments 端点走 `multipart/form-data`（PowerShell 5.1 无 `-Form`，脚本内手工构造 boundary）；PS 5.1 兼容（ASCII-only 注释）。

## 2. 前置条件（本机实测，2026-12-28）

| 前置 | 现状 | 缺口 |
|---|---|---|
| GitCode 仓库 | `git remote origin` = `https://gitcode.com/lynch_liu/DSH.git`；API 探测（带假 token）HTTP 401 → 表面存在、需真实 token | 仓库在 GitCode 就绪；**启用需 PAT** |
| 发布 token | 环境无 `GITCODE_TOKEN`/`GITCODE_PAT` | 启用需：GitCode 仓库 Settings → 私人令牌（勾选 `projects` 读写），导出为 `GITCODE_TOKEN` |
| tag | 本地无 tag | 启用需：`git tag v0.1.0 && git push origin v0.1.0`（脚本不建 tag，防误发） |

**启用顺序**：① 生成 PAT → ② 建/推 tag → ③ 本机 dry-run 演练（§3）→ ④ `-Upload` 真实上传。缺任何一步，脚本**明确报错退出**，不会伪造上传成功。

## 3. 本机用法（构建机 dry-run → 测试 tag → 上传）

```powershell
# ① dry-run 演练（默认 DryRun，零网络外发；只在本机算 sha256/渲染说明/打印计划）
powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\release-shell.ps1 `
  -Tag v0.1.0-test -Apk android\build\shell.apk

# ② 测试 tag 验证（本地建 tag，演练完整链路；tag 验证后删除）
git tag v0.1.0-test HEAD
# …跑 ①（-Tag v0.1.0-test）→ 核对计划输出 → git tag -d v0.1.0-test

# ③ 真实上传（前置条件齐备后；token 只走 env，不落盘、不回显）
$env:GITCODE_TOKEN = '<PAT>'
git tag v0.1.0 && git push origin v0.1.0
powershell -NoProfile -ExecutionPolicy Bypass -File android\ci\release-shell.ps1 `
  -Tag v0.1.0 -Apk android\build\shell.apk -Upload
```

参数速查：

| 参数 | 含义 |
|---|---|
| `-Tag <name>` | 发布 tag（须已存在；不传则取 `git describe` 最近 tag） |
| `-Repo owner/name` | GitCode 仓库；不传则从 `gitcode.com` remote 解析 |
| `-Apk <path>` | 直接发布已有 APK（跳过构建） |
| `-SkipBuild` | 显式不构建（与 `-Apk` 同用） |
| `-DualAbi` / `-Arm64Only` | 构建时 ABI 口径（默认 arm64-v8a） |
| `-AssetName <name>` | Release 内文件名（默认 `DSHA-shell-<tag>.apk`） |
| `-NotesFile <md>` | 追加到版本说明的额外 markdown |
| `-Prerelease` | 标记 prerelease |
| `-Upload` | 真实上传（缺省 = dry-run） |
| `-OutDir <dir>` | sidecar/说明/manifest 输出目录（默认 `android/ci/out/`，gitignore） |

产物（均在 `android/ci/out/`，不入库）：`<asset>.sha256`、`release-notes-<tag>.md`、`release-manifest-<tag>.json`（证据：tag/commit/sha256/体积/mode）。

## 4. CI 半段（暂缺）

`.github/workflows/release-shell.yml` 已按 2026-12-28 决策移除（GitHub 不再是通道）。GitCode 侧 CI（GiteeGo 流水线）接入方式以后另议；当前口径 = **本机构建机 + 脚本上传**（同 android/ci/README §6 口径：构建机工具链绑定本机，CI 只适合交接半段）。

## 5. 安全口径

- token 只经 env/参数进内存，**不回显、不落盘、不进 manifest**；manifest 只记 `hasToken` 布尔。
- 脚本**不创建 tag**、**不删 tag**；tag 由人显式建并推送。
- 上传后必回读 `GET /releases/tags/<tag>` 校验：2 个 asset 在、大小一致（GitCode asset 字段口径与 GitHub 不同，按 presence+size 校验，不过即失败）。
- 当前签名 = debug keystore（正式签名件未就绪，与 android/ci/README §6 同口径）：Release 页已注明「正式签名件待就绪」；正式 keystore 就绪后换 build.ps1 的 keystore 参数即可，链路不变。
- GitCode 国内可达性优于 GitHub（D-9 原风险的缓解），用户侧安装走「浏览器直下 + 手动安装」，不依赖应用商店。

## 6. 本次验证记录

- 2026-12-27（t2，GitHub 版）：dry-run PASS（sha256 `bbf48f008778ab9b…`，396,928,501 B）；前置缺失如实登记未启用。
- 2026-12-28（GitCode 版重写后）：`-Tag v0.1.0-test -SkipBuild -Apk android\build\shell-t88.apk` dry-run **PASS（exit 0）**——PS 5.1 解析通过、repo 从 gitcode remote 解析为 `lynch_liu/DSHA`、签名闸通过、计划调用打印（GitCode API v5 端点），测试 tag 建后即删，零外发。**真实上传路径（multipart attachments）未经真实 token 验证**，首次 `-Upload` 前先 dry-run 核对计划。
