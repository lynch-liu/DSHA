# 引擎发布运维 RUNBOOK（供委派 Agent 读取并执行）

> **文档状态**：v1.0 · 2026-12-29 由 docs-writer 汇编（t29）。
> **取代关系**：本文件为新建手册（原 t27 内容并入——t27 已 cancelled，其交付物从未落盘，本手册按当前实现态重写）。它面向「把 DSHA 引擎基线从 0.3.0-rc.4 升到 v0.4.0-rc.1」已验证流程，供后续发版（0.4.x 后续 / 正式 GA）直接复用。
> **证据引用原则**：所有数字、清单、命令均以既有证据文件为准，本手册**只引用路径、不复制内容**；执行前先打开对应证据文件核对当前值（上游制品会漂移）。
> **当前事实基线（2026-12-29）**：
> - `engine-v0.4.0-rc.1` 已发布（GitHub `lynch-liu/DSHA`，release id=501076636，四资产 uploaded）。**当前发布资产为 t26 安卓剪枝版**：zip 330,207,005 B（314.9 MiB）/ 87,601 条目 / sha256 `c037df53fd41897de670b3b68c66e65da3e2abaf007a4bc0e309109b50cf784b`，清单 `engine-latest.json` 2,444 B，生产密钥 `dsh-prod-20261228` 签名，独立验签 PASS（证据 `repo/spike/evidence/T26-PRUNE-040/README.md`）。早期全量件 zip 256,340,869 B / sha256 `ca0b310c…` 与旧清单保留作历史件（已被剪枝版替换）。
> - 壳 APK 当前口径 `repo/android/build/shell.apk` 609,249,563 B，sha256 `3160688D86DA835CF0ABFA159F779A80A7F4B0769D5F045573D6A2AB69CC3347`，内嵌 engine.zip 361,440,752 B（`build/assets/engine/engine.zip`，含壳层附加件）。t6 真机升级验收用的包是 609,097,800 B 口径（sha256 `092112d1…d9d`），两包差在 payload 附加件。
> - **slim 129.2 MiB（135,548,087 B / sha256 `7ac55ff75281936fb079639f7f447dec4002e76d72838fd85e8e427e5346806b`）是 t14 对 0.3.0-rc.4 的实测**，不是 0.4.0-rc.1；用户 2026-12-29 拍板「不再精简」，0.4.0-rc.1 照常发布全量包（+89.1% vs 0.3 slim）。见 `repo/spike/evidence/T102-040RC1/README.md` §2。
> - t26「安卓剪枝版」**已完成并发布**（剪枝 zip 330,207,005 B / sha256 `c037df53…cf784b`，见文首基线）。**签名 canonical 修复**：`publish-engine.mjs` 此前与壳侧 `EngineManifest.kt` 两处不一致（JSON 内 `/` 被错误转义为 `\/`；壳走 typed Manifest 路径，缺失键应为 Kotlin null 剔除而非 `"null"` 字面量）——修复后重签并替换发布资产；**此前发布的 engine-latest.json 按壳口径验不过，qa 若验旧清单得 false 即此因**。

---

## 0. 变量约定（每个 PowerShell 窗口先设一次）

```powershell
$Repo        = "C:\LOCAL\DSHA\repo"
$Node        = "C:\Program Files\nodejs\node.exe"   # v24.22.3（与引擎一致）
$UpstreamVer = "0.4.0-rc.1"                          # 本次发版目标（换版时改）
$BaseVer     = "0.3.0-rc.4"                          # 上次已发布基线
$KeyId       = "dsh-prod-20261228"                   # 生产签名密钥 id
$Serial      = "<从 adb devices -l 第一列原样抄入>"   # 真机序列号（当前 d25353bb）
$Pkg         = "com.dsh.shell"
```

- 所有 adb 调用带 `-s $Serial`；原始输出优先 `Tee-Object` 落文件，证据归档到 `repo/spike/evidence/<卡>/`。
- 证据目录根：`C:\LOCAL\DSHA\repo\spike\evidence\`；构建机工作目录 `C:\LOCAL\DSHA\repo`。
- 涉及凭据/token 的日志只留本机，不入公开仓库。

---

## 1. 官方发版监测

**目的**：上游 `@deepseek-ai/dsh`（及 `@deepseek-ai/dsh-web-frontend`）发新版时，第一时间发现并评估是否跟进。

```powershell
# 1) 查 npm 上游最新版本（registry.npmmirror.com 与 registry.npmjs.org 双查，国内可达性兜底）
& $Node -e "fetch('https://registry.npmmirror.com/@deepseek-ai/dsh').then(r=>r.json()).then(j=>console.log('latest=',j['dist-tags'].latest,'modified=',j.time[j['dist-tags'].latest]))"
& $Node -e "fetch('https://registry.npmjs.org/@deepseek-ai/dsh').then(r=>r.json()).then(j=>console.log('latest=',j['dist-tags'].latest))"

# 2) web dist 版本与 dsh 版本对齐核对：dsh-web-frontend 的 dist 才是壳装载的前端
& $Node -e "fetch('https://registry.npmmirror.com/@deepseek-ai/dsh-web-frontend').then(r=>r.json()).then(j=>console.log('fe-latest=',j['dist-tags'].latest))"
```

- **判据**：两 registry 的 `latest` 一致且高于当前 `$UpstreamVer` → 触发一次发版评估（走 §2 起全流程）；不一致 → 先查镜像同步延迟，`registry.npmjs.org` 为准。
- **web dist 口径（t2 教训，勿回退）**：正式发布件的 web dist **取 npm 发布包 `@deepseek-ai/dsh-web-frontend@<ver>` 的 dist**，不用本地 vite 重建（dsh-src 工作树有本地脏改，不可用于干净构建）。证据：`repo/spike/evidence/T102-040RC1/README.md` §1。
- 台账门禁在 §2 装配前强制执行（补丁失配即停），见 §2.2。

---

## 2. 安卓剪枝（平台原生二进制剔除）

> 引用主证据：`repo/spike/evidence/T102-CI-LINUX-SIZE/ledger-record.md`（t14 剪枝实测台账，含正则清单与装配/打包命令）。
> **口径**：Android 引擎用不到桌面/其它平台原生二进制，npm registry 无 android 变体；保留纯 JS 壳，运行时缺原生件以 `MODULE_NOT_FOUND` 优雅降级。

### 2.1 装配（closure + 平台剪枝）

```powershell
# 平台剪枝正则清单在 assemble-engine-tree.mjs 的 PRUNE_PLATFORM_PACKAGES（t14 起）：
#   /^@deepseek-ai\/libreoffice-kit-(win32|darwin|linux|wasm)/
#   /^sherpa-onnx-(win|linux|darwin|macos|wasm)/
#   /^@deepseek-ai\/dsh-cua-(windows|darwin|linux)/
#   + win32 原生 helper：node-addon-require-builtin-win32-x64-msvc、dsh-win32-process、
#     dsh-sandbox-windows-acl、dsh-pwsh-local、dsh-util-bwrap
node engine/tools/assemble-engine-tree.mjs `
  --upstream-src out/in/upstream-ws `
  --out out/in/engine-tree --patches js/patches `
  --ledger-config js/ledger/dsh-ledger.config.json --plugins . `
  --expect-upstream-commit <40位hex真提交> --dsh-version $UpstreamVer `
  --engine-version $UpstreamVer --no-install `
  --report out/in/engine-tree/assembly-report.json
```

- **判据**：`PASS`（如 t14：workspace 395 / 拷贝 695 / 常规文件 42,408 / 补丁 16/16 应用 / 平台剪枝 3 项）；报告块记录 `prunedPlatformPackages`（name/why/key/rawBytes）。
- `--expect-upstream-commit` 必须 40 位 hex 真提交（npm 工作区口径提交）；scoped workspace glob（`packages/@*/*`）解析 bug 已在 t14 修复，388 个 @deepseek-ai scoped 包全部入闭包。
- `--no-install` 复用 npm 工作区已装闭包；全量安装耗时以 CI 为准。

### 2.2 补丁台账门禁（装配前置，强制）

```powershell
# 台账工具在 toolchains/out/ledger-stage（工作目录 C:\LOCAL\DSHA\repo\toolchains\out\ledger-stage）
# 报告落 repo/out/engine-upgrade-report.{json,md}
node <ledger-tool入口> --base $BaseVer --candidate $UpstreamVer
```

- **判据**（0.4.0-rc.1 实测，`repo/out/engine-upgrade-report.md`）：补丁 可用 15 / 小漂移 1（`19-tool-command-owners.patch` offset/fuzz）/ 新失败 0 / known-broken 0 / retired 7；指南 区间内新增 28 / 共 335。**新出现失败 > 0 → 停止，回 captain**。
- 小漂移补丁能打上但基线在动，下次可能真失败——记录并在下一轮优先复核。

### 2.3 t26 安卓剪枝版（可选，仅当用户/ captain 拍板继续）

证据：`repo/spike/evidence/T26-PRUNE-040/README.md`。构建脚本 `C:\LOCAL\DSHA\.t26-prune-zip.mjs`（确定性 ZIP：deflate-9、固定 1980 DOS 时间戳、ZIP64、UTF-8 名、字典序路径）。

- **整目录剔除清单**（16 条，README §剪枝清单）：`@trycua/cua-driver-win32-x64-msvc`、`@img/sharp-win32-x64`、`@rolldown/binding-win32-x64-msvc`、`@esbuild/win32-x64`、`@wecom/cli-win32-x64`、`lightningcss-win32-x64-msvc`、`@deepseek-ai/dsh-cua-macos`、`dsh-cua-windows`、`@vscode/ripgrep-win32-x64`、`@koromix/koffi-win32-x64`、`@ubjs/node-win32-x64-msvc`、`dsh-win32-process`、`node-addon-system-darwin-arm64/darwin-x64/linux-x64`、`dsh-sandbox-windows-acl`。
- **子树剪枝**：`@tencentcloud/tmeet/dist`、`node-pty/prebuilds`、`libreoffice-kit/frame-forwarding/prebuilds`、`dsh-cua-animations/native/macos`、`dsh-app-cast/native/macos`。
- **残余保留**（不可剪）：pnpm dist 内 `@reflink/reflink-darwin-*`/`reflink-win32-*.node`（约 1.47 MB，files 声明 require 解析路径，剪掉破坏安装）、`dsh-desktop` `icon-macos.png`（约 0.27 MB）、vendor 树不剪。
- **体积表（t26 实测）**：APK 内嵌 baseline 361,425,766 B；剪枝 zip 330,207,005 B（−8.6%，−31,218,761 B）；早期已发布全量件 256,340,869 B（剪枝版 +73.9 M：新增 arm64 运行时件）。npm 闭包平台载荷实际约 30 MB 量级，未达 ~150 MB 预期——大头是必须保留的 arm64 运行时。
- **注意**：t26 首次尝试 failed（MAX_TOKENS），产物未生成；**重做前先与 captain 确认口径**（用户「不再精简」vs 0.4 补发剪枝版）。

---

## 3. shim / closure-extra 口径

**结论先行**：当前生产路径**不再需要 liblogshim**（t9 重链后 arm64 libnode 自带 `-llog`，`S-2-EMU/APP-PROCESS-DLOPEN.md` 实测 APK 应用进程零 shim 全绿）。shim 仅作历史口径与对照实验保留。

| 口径 | 状态 | 证据 |
| --- | --- | --- |
| `liblogshim.so`（t17 实验路径） | 仅历史：baseline libnode（旧 hash `0cde2414…519c`）+ shim 跑通三档冒烟；t9 重链后必须复跑无 shim 版 | `repo/spike/evidence/R4-RUNNER/A-runner.md` |
| `node-runner.sh` 包装器 | tracked（`repo/scripts/node-runner.sh`）：固定运行时库搜索路径、导出 `DSH_RUNNER_ENGINE_ROOT`，`exec node-runner "$@"` 保留退出码 | 同上 §2 |
| closure-extra 补全 | t10 engine.zip 闭包不完整（3260/16570 条），t103-split 用 `closure-extra.zip`（13,311 文件 / 21,337,260 B）按文件级差集补齐；**完整性优先于软线** | `repo/spike/evidence/T103-split/README.md` §3 |
| `-CompletePayload` 壳装载载荷 | T102 engine-base.zip 实测残缺，壳出包用 `build/payload-staging`（t27 tree + r4-runner dist 闭包 + t10 closure 补全，16,586 条）替代 | `repo/android/build.ps1` L213–220、`build/scan-payload-missing.ps1` |
| twin shim 注入 | t10 D1 把 twin shim 注入 `node_modules/@deepseek-ai/dsh-web-frontend`（前端锚点）；package.json 必须单串写出（`WriteAllText`），数组拼接会写真实换行致 `ERR_INVALID_PACKAGE_CONFIG` | `T103-split/README.md` §2 踩坑 |

**执行**：壳出包一律带 `-CompletePayload`（见 §4）；`engine-base.zip` 原样留档 + 台账 sidecar，壳装载载荷在其上叠加壳层附加件（build.ps1 L175–176）。

---

## 4. 打包（node-runner + arm64 原生件）

### 4.1 引擎出包（engine.zip + manifest）

```powershell
# dist 载荷（排除 .map）
node engine/tools/dist-payload.mjs filter --src out/in/web-dist-src/dist `
  --out out/in/dist-payload --dsh-version $UpstreamVer `
  --upstream-commit <40位hex真提交>

# slim 装配（--no-install 复用 npm 工作区已装闭包）
node engine/tools/assemble-engine-tree.mjs --upstream-src out/in/upstream-ws `
  --out out/in/engine-tree --patches js/patches `
  --ledger-config js/ledger/dsh-ledger.config.json --plugins . `
  --expect-upstream-commit <40位hex真提交> --dsh-version $UpstreamVer `
  --engine-version $UpstreamVer --report out/in/engine-tree/assembly-report.json --no-install

# 出包（本地占位 keyId；发布环境换生产 key，见 §6）
$env:ENGINE_SIGN_KEY_ID='t040-local-rc1-test-key'
node engine/tools/engine-pack.mjs --release --engine-tree out/in/engine-tree `
  --dist-bundle out/in/dist-payload --ledger-report out/engine-upgrade-report.json `
  --expected-dsh-version $UpstreamVer --engine-version $UpstreamVer `
  --expect-dist-digest <dist-sha256> --expect-artifact-name "web-dist-$UpstreamVer-<sha8>" `
  --expect-upstream-commit <40位hex真提交> `
  --prebuilts engine/prebuilts/arm64-v8a --expected-abi arm64-v8a `
  --out out/in/engine-pack
```

- **判据**：`PASS（release）`；产物 `out/engine/{engine.zip,engine-manifest.json,engine.sha256,engine-size-report.{json,md}}`。0.4.0-rc.1 实测：payload 70,009 文件 / 原始 869,795,650 B / engine.zip 256,340,869 B（244.47 MiB）/ 压缩率 0.2947 / dist 14 文件 859,350 B（证据 `T102-040RC1/README.md` §2–3）。
- **体积对比口径**：0.3 slim 135,548,087 B → 0.4 slim 256,340,869 B（+89.1%，大头为保留的 win32 平台 optionalDependencies：tmeet 20.5 MB、cua-driver-win32 9.2 MB、sharp-win32-x64 8.6 MB、rolldown-win32 8.0 MB 等，见 `T102-040RC1/README.md` §2 与 `T102-CI-LINUX-SIZE/ledger-record.md` §5 下一轮候选）。

### 4.2 壳 APK 构建

```powershell
# payload staging（t29 口径：t27 tree + r4-runner dist 闭包 + t10 closure 补全）
# 脚本：repo/android/build/t29-payload-complete.ps1（先跑，缺 staging 直接 throw）

# 正式构建
powershell -ExecutionPolicy Bypass -File repo/android/build.ps1 -Arm64Only -CompletePayload
(Get-FileHash -Algorithm SHA256 repo/android/build/shell.apk).Hash
```

- **判据**：`BUILD OK`；`abis: arm64-v8a; native ok; kotlin ok → dex; aapt2 ok; trusted keys aggregated N key(s)`；`preinstall（t82）：9 插件 + 3 builtins`（报告 `build/preinstalled-plugins.json`）；`shell payload: <N> 文件，sha256=…`。
- **口径**：`-CompletePayload` 完全载荷 = 0.4 引擎 + 9 插件预装 + native（609 MB 量级）；不带开关的 T102 原口径（3260 条残缺闭包）**不可用于设备启动**。
- **client version**：0.4 上游已把版本字面量内联进 bundle（5 个 bundle 带 '0.4.0-rc.1'），无占位符需替换（build.ps1 判 already-inlined）；占位符与版本字面量皆无才 throw。
- **踩坑**：npm registry 网络抖动（ECONNRESET）→ preinstall 网络重试；`Copy-Item -Recurse -Force` 对已存在同名文件不覆盖 → 先删后拷（t35 修复）；bundle 目录名必须 `files/bundles/dsh-mobile`（D-8 口径，技术标识符保留 dsh-mobile）。

---

## 5. 探针验收（启动 / 插件加载 / 资产兼容层）

### 5.1 主机侧 E2E（EngineRealPackageE2E，release 模式）

```powershell
java -Dreal.zip=repo\out\in\engine-pack\engine.zip `
     -Dengine.version=$UpstreamVer -Dengine.dshVersion=$UpstreamVer `
     -Dengine.nodeVersion=24.22.3 -Dengine.baseline=$BaseVer `
     -cp build\e2e-out;build\shim;build\engine-update-check-out;build\json-real.jar;build\classpath-combined.jar;<kotlin-stdlib.jar> `
     EngineRealPackageE2E
```

- **判据**：`passed=N failed=0 exit 0`。0.4.0-rc.1 实测 **25/0**（`repo/android/build/e2e-run14-040rc1-real040.log`）：阶段0 壳清单门禁 Available → 阶段1 真实包升级提交 committed → 阶段2 探针失败回滚旧版立即可用 → 阶段3 upgradeStaged 双确认提交成功 → 阶段4 GC 保基线/回落/decideEnsure 三态。
- **PowerShell 坑**：`-D` 选项须置于主类**前**或走 `JAVA_TOOL_OPTIONS`，直接跟在主类后会被当应用参数忽略（run12 教训）。

### 5.2 真机验收（OnePlus 7T Pro / d25353bb）

- **升级链路 PASS（t6）**：检查更新 → 下载（双确认 1）→ 暂存解包 → 安装确认（双确认 2）→ tap 安装 → 探针（observer action `com.dsh.shell.ENGINE_LISTEN`，httpReady `http://127.0.0.1:<port>/?token=…`，http code=401）→ engine-current 切换。冷重启后 `dsh web listening http://127.0.0.1:<port>` → 引擎生效。证据：`repo/spike/evidence/t6-upgrade/REPORT.md`。
- **OOM 修复回归**：下载/导入大包时 `java.lang.OutOfMemoryError`（全量读入内存）→ 改流式 64 KB 缓冲（`sha256OfFile`），涉及 `EngineDownloader.kt`/`EngineManagementScreen.kt`/`EngineUpdater.kt`；回归包 `t6-shell-fixed.apk` 全流程通过。
- **FR-COMPAT-1（PASS）**：升级后 `DSH-COMPAT asset compat: serve dsh-claude-style/fonts/*.woff2 (…B, font/woff2)` 多次命中；管理页 ⑤ 插件兼容清单列出 `dsh-claude-style（缺 ./assets/* export 标记）　裸根相对引用 8 条`。证据：`repo/spike/evidence/t5-compat/REPORT.md` §1、`t6-upgrade/REPORT.md` §5。
- **插件加载**：9 插件预装 + 3 内置，升级后 SPA 正常打开、引擎 ready（`spa-after-upgrade.png`）。
- **开屏/图标**：launcher 自适应图标、开屏黑底居中撤层 PASS；开屏 logo 实测约 0.703×（非严格 1:1，用户已拍板保持现状）。
- **长会话内存**：soak 峰值 PSS 446.8 MiB / RSS 644.7 MiB，37 轮 35 min 无崩溃（合成负载口径）。证据：`t5-compat/REPORT.md` §3。

### 5.3 真机验收清单引用

> 设备侧完整验收清单（接入自检 / S-2 / S-3 / S-5）见 [`RUNBOOK-device.md`](RUNBOOK-device.md)，本手册不重复；此处只列引擎发布相关增量项。

| 项 | 判据 | 证据 |
| --- | --- | --- |
| 升级 E2E | §5.2 全流程 PASS | `t6-upgrade/REPORT.md` |
| 资产兼容层 | `asset compat: serve` 日志 + `X-DSH-Compat` 响应头 + ⑤ 清单 | `t5-compat/REPORT.md` §1 |
| 插件预装 | 9 插件 + 3 内置出厂，SPA ready | `t6-upgrade/REPORT.md` §6 |
| 引擎版本生效 | `dsh web listening` + 冷重启 engine dir 指向新树 | `t6-upgrade/REPORT.md` §3 |

---

## 6. 签名发布（keyId=dsh-prod-20261228）

证据：`repo/spike/evidence/T4-PUBLISH-040RC1/README.md`、`repo/engine/trusted-keys/README.md`。

```powershell
# 1) 签名（生产密钥；私钥经 ENGINE_SIGN_KEY_FILE 传入，用完即删临时 PEM）
node repo/engine/tools/sign-engine-manifest.mjs --manifest repo/out/release/engine-latest.json `
  --key-file <解密后的 prod-key.pem> --key-id dsh-prod-20261228

# 2) 上传（GITHUB_TOKEN 从 git credential fill 取；zip 大资产走 curl）
node repo/engine/tools/publish-engine.mjs upload `
  --release-dir repo/out/release --tag "engine-v$UpstreamVer" --repo lynch-liu/DSHA `
  --dist-tar repo/out/release/dist-archive/web-dist-$UpstreamVer-<sha8>.tar.gz --upload

# 3) 未认证下载发布件并独立验签
curl.exe -sSL -o out/release/published-engine-latest.json `
  https://github.com/lynch-liu/DSHA/releases/download/engine-v$UpstreamVer/engine-latest.json
node repo/engine/tools/verify-prod-manifest.mjs repo/engine/trusted-keys/dsh-prod-20261228.json `
  out/release/published-engine-latest.json
```

- **判据**：`shell-style production-key verify: true`；`sig.keyId: dsh-prod-20261228 | algo: ed25519`；zip 下载后 sha256 与 manifest 一致。
- **签名口径**：`engine/tools/sign-engine-manifest.mjs`（canonical JSON，strip 空串后按 key 排序），与壳 `EngineManifest.kt` 验签口径一致。
- **密钥保管**：私钥加密存仓库外 `C:\LOCAL\DSHA\private\engine-signing-key.prod.pem.enc`（AES-256-GCM，备份 `C:\LOCAL\DSHA\private\backup\`），口令与交接说明见 `C:\LOCAL\DSHA\private\钥匙交接单.md`（用户本人保管，仓库与日志中均无明文）。公钥 `repo/engine/trusted-keys/dsh-prod-20261228.json` 进 APK assets，壳首启 `seedTrustedKeys` 写入 `files/engine-trusted-keys.json`。
- **换钥流程**（万一需要）：生成新钥对 → 新公钥 JSON 入 trusted-keys → 出新 App 包 → 旧 keyId 从清单停用（旧公钥可保留，多钥共存安全）。

---

## 7. engines.dsh 清单重签（替换 release 资产时）

> **背景**：t26 目标「替换 release 资产并重签 engines.dsh（同 versionId）」——即发布资产（engine.zip / engine-latest.json）变更时，**同 versionId 重签清单**，保持 versionId 稳定、只换资产字节与签名。

- **触发**：§2.3 剪枝版替换 §4.1 的 engine.zip，或任何 release 资产字节变化但 versionId 不变。
- **动作**：重跑 §6 的 `sign-engine-manifest.mjs`（同 `--key-id dsh-prod-20261228`），`engine-latest.json` 的 `zip.size`/`zip.sha256` 更新、`sig` 重签，`engine.version`/`dshVersion` 保持 `$UpstreamVer`。
- **判据**：未认证下载发布件 `verify-prod-manifest.mjs` PASS；manifest 内 `zip.sha256` 与新资产一致。
- **注意**：`preinstalled-plugins.json`（`repo/android/build/preinstalled-plugins.json`）每次打包在线读 registry `latest` 选兼容版本——**重新构建可得到更新的兼容版本，这是特性也是可复现性缺口（没有离线锁版门）**；替换资产后必须重跑 §4.2 壳构建，使新清单随包分发。
- **0.4 已知门禁**：0.4 引擎启动时按 `engines.dsh` 门禁停用 `@dsh-android/plugin-device@0.1.0` 与 `@dsh-android/android-shell@0.1.0`（均要求 dsh 0.3.0-rc.4），属版本门禁非崩溃（证据 `t21-acceptance/REPORT.md`、`M4-PERF-BASELINE/REPORT.md`）。**升级插件 engines 范围或出兼容版本前，14 项设备工具与能力桥在 0.4 上的激活状态需复验**（PRD v2 U-9）。

---

## 8. 用户侧验证口径

| 项 | 口径 | 证据 |
| --- | --- | --- |
| 升级可用性 | 管理页检查更新 → 下载 → 双确认 → 提交 → 探针 → 生效；冷重启 engine dir 指向新树 | `t6-upgrade/REPORT.md` |
| 数据安全 | `install -r` 保 dsh-home 用户数据；升级只新增引擎树；无备份还原操作 | 同上 §8 |
| 回滚目检 | 管理页「回滚上一版」按钮目检（t6 因工具限制 BLOCKED，目标树在盘、代码路径在）；建议用户手动 30 秒目检或 CDP 恢复后补测 | `t6-upgrade/REPORT.md` §7 |
| 充电触发 | 物理拔插补测（U-4） | PRD v2 §9 |
| 资产兼容 | FR-COMPAT-1 PASS（serve 日志 + ⑤ 清单） | `t5-compat/REPORT.md` |
| 品牌图标/开屏 | launcher 图标 + 开屏黑底居中撤层 PASS；logo 0.703× 保持 | 同上 §2 |
| 长会话内存 | soak 峰值 PSS 446.8 MiB / RSS 644.7 MiB，无崩溃 | 同上 §3 |

---

## 9. 回滚 / 异常处理

| 异常 | 处置 |
| --- | --- |
| 探针失败（升级后探针不通过） | `EngineInstaller` 自动回滚到旧树（受保护基线 GC 保留），journal 落 `probe-failed rollback`，旧版立即可用；无需人工干预（`EngineRealPackageE2E` 阶段2 已验证） |
| 下载 OOM | 流式 64 KB 缓冲 sha256（已修）；若再现，检查 `EngineDownloader.sha256OfFile` 是否被绕过 |
| 补丁台账新失败 > 0 | 停止发版，回 captain；小漂移补丁优先复核 |
| npm registry 不可达 | 双 registry 探测；preinstall 网络重试；仍失败则用本地 staging 缓存 |
| 签名验签失败 | 检查密钥 id/公钥表；私钥口令错误则按钥匙交接单恢复；never 在日志输出明文私钥 |
| 设备升级后引擎不生效 | 查 `engine-current` 指向；`dsh: disabling profile plugin row …` 属版本门禁非崩溃；engine dir 与 journal 对照 |
| 用户数据损坏 | 引擎树独立（engine-<sha16>），dsh-home 用户数据不动；`install -r` 不触用户数据域 |

**回滚按钮目检（U-3）**：目标树在盘、代码路径 `EngineManagementScreen.confirmRollback → EngineRollback.previousSha16 → doRollback` 存在；目检入口为 WebView 内容区，uiautomator 只见原生头部，需 CDP 或用户手动。

---

## 10. 剪枝清单维护机制（官方新增平台包如何发现并补录）

> 目的：上游每次发版可能新增平台原生包（win32/darwin/linux/wasm 子包），剪枝清单必须同步补录，否则闭包膨胀或运行时缺件。

1. **发版后盘点**：§1 监测到新版后，对 `out/in/engine-tree/node_modules/` 全树跑平台包扫描：
   ```powershell
   # 列出所有平台原生子包（win32/darwin/linux/wasm/macos 关键字）
   Get-ChildItem repo\out\in\engine-tree\node_modules -Directory |
     Where-Object { $_.Name -match 'win32|darwin|linux|wasm|macos' } |
     Select-Object -ExpandProperty Name
   ```
2. **对照剪枝清单**：与 `assemble-engine-tree.mjs` 的 `PRUNE_PLATFORM_PACKAGES`（§2.1）与 t26 整目录清单（§2.3）diff；新增平台包 → 补录正则/路径。
3. **闭包审计**：装配报告 `assembly-report.json` 的 `prunedPlatformPackages` 记录每项 name/why/key/rawBytes；未剪的平台 optionalDependencies 字节（t14 §5 遗留：tmeet 20.5 MB、cua-driver-win32 9.2 MB、sharp-win32-x64 8.6 MB 等）列为下一轮剪枝候选。
4. **残余保留复核**：pnpm dist 内 `@reflink/reflink-darwin-*`/`reflink-win32-*.node`（files 声明 require 解析路径）、`dsh-desktop` `icon-macos.png`、vendor 树——剪掉破坏安装，勿动。
5. **台账同步**：新剪枝项写入 `T102-CI-LINUX-SIZE/ledger-record.md` §5 遗留表；t26 README 体积表回填实测。
6. **门禁**：装配报告 `prunedPlatformPackages` 为空且上游新增平台包 → 视为漏剪，停止出包回 captain。

---

## 11. 日常运维速查

```powershell
# 真机状态
& $adb -s $Serial shell getprop ro.build.version.release
& $adb -s $Serial shell pidof $Pkg
& $adb -s $Serial shell pidof "${Pkg}:engine"

# 引擎当前树
& $adb -s $Serial shell run-as $Pkg ls files/engine
& $adb -s $Serial shell run-as $Pkg cat files/engine/engine-current

# 发布资产核对（未认证）
curl.exe -sSL https://github.com/lynch-liu/DSHA/releases/latest
node repo/engine/tools/verify-prod-manifest.mjs repo/engine/trusted-keys/dsh-prod-20261228.json out/release/published-engine-latest.json

# 壳构建
powershell -ExecutionPolicy Bypass -File repo/android/build.ps1 -Arm64Only -CompletePayload
```

> **真机验收清单引用**：设备侧完整清单（接入自检 A1–A8 / S-2 步骤 1–6 / S-3 步骤 1–4 + 追加补测项 / S-5 保活白名单）见 [`RUNBOOK-device.md`](RUNBOOK-device.md)。本手册只覆盖引擎发布链路；设备接入、ROM 保活矩阵、权限深链等按该文件执行。

---

## 12. 证据索引

| 环节 | 证据文件 |
| --- | --- |
| 发版监测 / web dist 口径 | `repo/spike/evidence/T102-040RC1/README.md` §1 |
| 补丁台账门禁 | `repo/out/engine-upgrade-report.{json,md}` |
| 剪枝正则清单 / 装配打包命令 | `repo/spike/evidence/T102-CI-LINUX-SIZE/ledger-record.md` |
| t26 安卓剪枝清单 | `repo/spike/evidence/T26-PRUNE-040/README.md` |
| shim / closure-extra | `repo/spike/evidence/R4-RUNNER/A-runner.md`、`repo/spike/evidence/T103-split/README.md` |
| 引擎出包命令 / 体积 | `repo/spike/evidence/T102-040RC1/README.md` §5、`repo/spike/evidence/T102/README.md` |
| 壳构建 / payload staging | `repo/android/build.ps1`、`repo/android/build/t29-payload-complete.ps1` |
| 主机侧 E2E | `repo/android/build/e2e-run14-040rc1-real040.log` |
| 签名发布 / 验签 | `repo/spike/evidence/T4-PUBLISH-040RC1/README.md`、`repo/engine/trusted-keys/README.md` |
| 真机升级验收 | `repo/spike/evidence/t6-upgrade/REPORT.md` |
| FR-COMPAT-1 / 品牌 / 长会话 | `repo/spike/evidence/t5-compat/REPORT.md` |
| 体积账 / U-3 定案 | `repo/spike/evidence/T103-size-accounting/README.md`、`repo/spike/evidence/T103-split/README.md` |
| 0.4 插件 engines 门禁 | `repo/spike/evidence/t21-acceptance/REPORT.md`、`repo/spike/evidence/M4-PERF-BASELINE/REPORT.md` |
| 设备侧验收清单 | `repo/docs/RUNBOOK-device.md` |

---

## 13. 变更记录

| 版本 | 日期 | 说明 |
| --- | --- | --- |
| v1.0 | 2026-12-29 | docs-writer 汇编（t29）：基于 0.3.0-rc.4 → 0.4.0-rc.1 已验证流程，10 节 + 日常速查；原 t27 内容并入（t27 cancelled 未落盘，本手册按当前实现态重写）。 |
