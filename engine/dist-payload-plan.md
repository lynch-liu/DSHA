# dist 进引擎增量包 · 方案定稿

| 项 | 内容 |
|---|---|
| 状态 | **定稿 v1.0**（2026-12-22，T302 前置 / 任务 t5） |
| 取代 | 2026-12-22 初稿（S-1a 产出）。初稿 §3 的环境变量注入作废；§6 三项待定已清零；初稿 §5「衍生 R3」改称「R2 关闭后的指纹约束」（不占用看板 R3 编号） |
| 源码核实基线 | dsh `0.3.0-rc.4`；`dsh-src` HEAD `9e7a0955611d0ce6ad198b8b750cbb90ee1d120b`（工作树含 S-1a 构建适配，见 §2.2） |
| 继承证据 | `spike/evidence/S-1a/build.md`、`spike/evidence/S-1a/dist-manifest.txt`、`spike/evidence/S-1-recon-0.3.0-rc.4.md` |
| 下游依据 | T102（engine.zip 组装）、T103/T301（安装/指针/恢复）、T305（探针）、T307（版本卡）、T501（发布） |
| 拍板同步（2026-12-23，docs3/t12） | 用户已拍板 **D-3＝首发引擎内嵌 APK**、**D-4＝APK `minSdk = 34`（Android 14，D-11 2026-12-27 取代原 Android 12/31）/ `targetSdk = 36`**（PRD §4.6）。本方案 v1.0 的 D1/D2/D3 与整树原子、同源同版、不做 dist 单独热更的设计**全部保留**；下文「下载/升级」步骤按 D-3 分时点读：**首发只需从 APK 内嵌的出厂 `engine.zip` 装载（T103 首启装载），联网下载/清单获取属 M3 OTA 升级，不实现首启下载分支**。清单 `minSdk` 以 APK 基线 34 为口径（D-11 后口径）；引擎 native 的 NDK 目标 API 26 是编译参数，不因 D-4 重编，不影响 dist 包。本文件只同步交付口径；T102 正式出包、APK 内嵌装配、T103 首启装载与任何成品实测仍未完成。 |

> **实施态补充（2026-12-27，t80–t88）**：上文是 `dsh 0.3.0-rc.4` 时期的定稿/计划口径，保留不改写。当前 `android/build.ps1 -CompletePayload` 已能把 t27 工程树打成真实出厂 `engine.zip` 并嵌入可运行 dev APK；t88 构建的 `assets/engine/engine.zip` 实测 **151,318,984 B**。相较原计划，现今出厂 payload 还包含：构建时解析的九个默认插件种子、与宿主同版本的 `node_modules/pnpm` CLI、无扩展名 `bin/dsh`、Android 预加载 `bin/android-env.cjs`，以及版本内联与 `runCli(globalThis.__dshaAndroidCliOptions)` 注入后的 `bin/dsh.mjs`。这些是构建期对 JS 树/模块树的增量，`libbili_node.so` 仍是随 APK 原生库分发的 runner，不属于 zip；运行时插件安装与配置落 `DSH_HOME/profiles/dsh-mobile`，升级 seed 默认保留用户变更。当前出包是 dev/手工产线，**不等于**本文 D3 的 CI 发布流水线、Ed25519 清单签名或 M3 OTA 已实现；体积、流程与安全验收以 `docs/PRD-DSH-WebUI-Android.md` §0.1、`docs/ARCHITECTURE.md` §7、`docs/SECURITY.md` §8 为准。

## 0. 决策摘要

| # | 问题 | 决定 |
|---|---|---|
| **D1** | dist 根注入方式（dsh 如何读到打包后的 `web/`） | **不是运行时注入，而是把 dist 作为真实 npm 包目录落在上游解析锚点**：`engine/<sha16>/node_modules/@deepseek-ai/dsh-web-frontend/`（最小 `package.json` + `dist/**`）。`dsh-web-app` 原有的 `require.resolve('@deepseek-ai/dsh-web-frontend/package.json')` 直接命中；dsh 源码零补丁、无环境变量、无启动参数。**口径限定（2026-12-23，t25）**：「零补丁」指 **dsh 上游源码零补丁**；组装期 `spike/tools/assemble-engine-flat.py` L168-201 另有一处 **NARB CJS shim 注入产物载荷**（`node-addin-require-builtin-android-arm64@0.0.0-spike-shim`：`mode 33188` / product `require-builtin` / backend `nodeabi` / abi `node-v<modules>` / execArgv `--expose-internals`，证据 `spike/evidence/S-2/07-real-engine-boot.txt` §3）——即「源码零补丁 ＋ 一处组装期 shim 注入」，不是绝对零改动；该注入是 NARB 在 bionic 上的装载必需，不进 dsh 源码面。初稿的 `DSH_WEB_FRONTEND_DIST` 在 0.3.0-rc.4 源码中不存在，废弃；引擎根目录的独立 `web/` 目录取消。 |
| **D2** | staging 原子移动 | **是**。dist 在解包阶段就写入 `files/engine-staging/<sha16>/node_modules/@deepseek-ai/dsh-web-frontend/dist/`，随整个 `<sha16>/` 目录一次同分区 `rename` 原子移入 `files/engine/`，**不单独搬运、不二次拷贝**；`fsync` 后 rename，`.installed` 在 rename 之后最后写；`current` 采用普通记录文件、临时文件 + rename 原子替换。 |
| **D3** | CI job 归属 | **本仓库发布工作流 `.github/workflows/release-engine.yml` 内的独立 job `build-dsh-web-dist`**，不是台账 job 的一部分，也不塞进引擎组装 job 内部。它产出 `web-dist-<dsh-version>-<dist-sha8>` artifact 与 `dist-manifest.json`；`build-engine` 以 `needs: [ledger, build-dsh-web-dist]` 依赖台账与 dist 两个 job，下载 artifact、复核版本与摘要后注入再打 engine.zip。 |

---

## 1. 现状与约束

- **npm tarball 不含前端 dist**（S-1 侦察）：`dsh-web-app` 依赖的 `@deepseek-ai/dsh-web-frontend` 是源码 workspace 包（`apps/web`），npm 上不存在；dist 只能从 dsh 源码 checkout 构建（构建链实测见 `spike/evidence/S-1a/build.md`）。
- **上游 0.3.0-rc.4 只认自己的解析锚点**（源码 `dsh-src/packages/bundle/web-app/src/index.ts:109-124`，编译产物 `lib/index.js:68-76`；调用点 `src/index.ts:209` / `lib/index.js:154`）：

  ```ts
  // packages/bundle/web-app/src/index.ts:116-124（零改动的事实契约）
  function resolveDistIndex(): string {
    const require = createRequire(import.meta.url)
    try {
      return join(dirname(require.resolve('@deepseek-ai/dsh-web-frontend/package.json')), 'dist', 'index.html')
    } catch {
      throw new Error('web-app: @deepseek-ai/dsh-web-frontend is not resolvable from this composition')
    }
  }
  ```

  JSDoc 明言：*“Dist location is workspace knowledge of this bundle: anchored on the frontend package manifest, not configured.”* `web-app` 的 `Config` 只有 `openBrowser` / `printUrl` / `surfaceContext` / `publicUrl`；`src/startup.ts:3,65-68`（编译后 `lib/startup.js`）的命令标志只有 host/port/public-url/trusted-host/no-open/TLS 一类参数，没有 dist 路径项；全仓 grep `DSH_WEB_FRONTEND` 无匹配。**结论：初稿「壳注入环境变量或启动参数、源码侧零改动」不成立——注入环境变量需要新增一条 dsh 源码补丁才可能生效，与「零改动」自相矛盾。**
- **dist 被读取的时机**：`FrontendStatic`（`dsh-src/packages/host/frontend-static/src/index.ts:119-141`）以 `distIndex` 的 `dirname` 为 `distRoot`，注册 webserver fallback，请求时 `readFile`，`ENOENT/EISDIR/ENOTDIR` 一律 404；`/` 的 index 经 `renderIndex` 注入 `<base href="./">`。因此：
  - manifest 解析不到 → `web-app` 的 `apply` 直接抛错，**启动失败**；
  - manifest 能解析但 `dist/index.html` 不存在 → **进程照常启动，只有 `/` 返回 404**（源码注释：“Existence is a request-time concern”）。上游 `packages/bundle/web-app/README.md:43,229` 写「dist is missing → startup stops with a build hint」，但 `web-app/src` 与 `frontend-static/src` 中没有任何启动期 `existsSync`/`statSync` 检查（`resolveDistIndex` 只解析 `package.json`），与 0.3.0-rc.4 代码行为不符；**以代码为准，并据此补强探针（§7）**。
- **引擎包内容**（PRD §7.1、plan.html §4）：`engine.zip` = dsh 本体 + Web 平面 bundle + 前端 dist + 我们的 JS 插件 + 构建期补丁，扁平 npm 树、无符号链接；解压后即 `<sha16>/node_modules/…`。profile（`files/dsh-home/profiles/dsh-mobile/`）与 `plugin-sources/` 不在引擎目录内、不受升级影响；`libnode.so` 等 `.so` 随 APK 原生库目录分发、也不在引擎目录内。**初稿 §3 把 `libnode/`、`profile/`、`plugin-sources/` 画在 `<sha16>/` 下是错的，本定稿更正。**
- **目录/升级约定**（plan.html §4.1/§4.2）：`files/engine/<sha16>/`（`.installed` 最后写）+ 保留 1 份 `<previous>` + 出厂引擎永不删；`files/engine-staging/` 是下载与解压暂存区，与 `files/engine/` 同分区、靠 rename 原子移入；9 步流程见 PRD §7.2。**web 前端 dist 属于引擎产物面，随引擎升级一起走。**

## 2. dist 的来源、版本锚定与发布载荷

### 2.1 同源同版

- 引擎升级到 dsh `X.Y.Z` ⟺ dist 由该版本源码构建。dist 载荷摘要计入引擎产物指纹 `<sha16>`（§6）：dist 变了 → 目录名变 → 走既有 9 步升级流程；不做 dist 单独热更。
- 引擎清单（PRD §7.3 的 `engine` 段，字段名由 T102/T501 定）必须携带 dist 三元组：`dist.version`（= dsh 版本）、`dist.sha256`（完整 payloadDigest）、`dist.sha8`；T307 版本卡与诊断导出读这三项。

### 2.2 构建链（继承 S-1a，CI 必须版本化）

- 实测链：`pnpm install` → `tsc-compat -b tsconfig.host.json`（≈96.8s）→ `tsdown --config-loader native`（≈23.7s）→ `tsdown --config-loader native --env.DSH_BUILD_FACE client`（≈19.1s）→ `node build-web-runner.mjs`（≈0.9s，vite build 本体 519ms）；Node 24.22.3、pnpm 11.28.5。
- S-1a 在受限沙箱内做了两类适配：① `build-web-runner.mjs` 绕过 esbuild 配置打包（沙箱禁 `spawn` 管道），以 Node 24 类型剥离加载 `apps/web/vite.config.ts`、`configFile:false` + `build.minify:'oxc'` 调 vite `build()` API；② `apps/web/vite.config.ts` 两处适配（`manualChunks` 返回 `null` 而不是 `undefined` 以适配 rolldown；跳过 Rollup-only 的 `productWebBundleIsolation` 发布门），另有若干离线 native binding junction 修补。
- **CI 落地要求**：CI 必须从 ledger 锁定的上游 commit **干净 checkout**，构建适配（runner 脚本、vite 配置适配、binding 修补）入仓版本化、由构建脚本显式施加；不得把本机 `dsh-src` 工作树（`git describe` 显示 `9e7a0955-dirty`）里的产物直接当发布件。CI Linux runner 无沙箱限制时优先走上游标准命令；若保留 `minify:'oxc'` 等适配，须由 CI 实测并在台账复核 `productWebBundleIsolation` 门。上游 rc 更新时构建适配随补丁池一起复核。

### 2.3 发布载荷筛选（与上游 npm 发布规则一致）

上游 `apps/web/.npmignore` 为 `*.map`，`apps/web/package.json` 的 `files` 为 `["dist","!dist/preview.html","!dist/preview","src"]`，且 `vite.config.ts:191-193` 说明 preview 面单独分组就是为了「发布载荷能整目录排除」。因此引擎内 payload = 上游 publish 后的 `dist/**`：

- **排除**：全部 `*.map`、`preview.html`、`preview/`（worker 预览是开发/测试面，运行时不需要）。
- **保留**：`index.html`、`manifest.webmanifest`、`favicon.svg`、`favicon-dark.svg`、图标 4 件、`assets/index-<hash>.js`、`assets/index-<hash>.css`、字体 woff2 ×3、`Montserrat-OFL.txt`。
- **S-1a 参考值**（工作树含上述构建适配，仅用于校验筛选口径；发布件以 CI 从固定 commit 构建为准）：原始构建 20 文件 4,027,494 B → 排除 6 文件（3 个 map、`preview.html`、`preview/bootstrap-*.js`、`preview/worker-*.js`）→ **发布载荷 14 文件 857,748 B**；`index.html` 的 6 个引用（JS、CSS、manifest、双 favicon、apple-touch-icon）全部在载荷内。

| S-1a 参考载荷（相对 `dist/`） | 字节 |
|---|---:|
| `apple-touch-icon.png` | 19,258 |
| `assets/fonts/Montserrat-OFL.txt` | 4,400 |
| `assets/fonts/montserrat-light-Cvd2VjE_.woff2` | 61,548 |
| `assets/fonts/montserrat-medium-B4OyO9CN.woff2` | 62,148 |
| `assets/fonts/montserrat-regular-DYep38cA.woff2` | 62,008 |
| `assets/index-C_bn-9UN.js` | 459,464 |
| `assets/index-kOaPdgKf.css` | 4,119 |
| `favicon-dark.svg`、`favicon.svg` | 3,634 ×2 |
| `icon-192.png`、`icon-512.png`、`icon-maskable-512.png` | 23,611 / 86,398 / 66,105 |
| `index.html`、`manifest.webmanifest` | 854 / 567 |

按 §5.3 规范行计算的 S-1a 参考 `distPayloadDigest` = `287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2`（`dist-sha8` = `287aa4e5`）。

## 3. D1 · dist 根注入：按上游解析锚点落成真实包（零补丁）

### 3.1 决定

把 dist 拷到上游运行时本来就会 `require.resolve` 的包目录，使它成为一个**真实的发行态 npm 包**。组装完成后的引擎目录（dist 相关切片）：

```
files/engine/<sha16>/                       # engine.zip 解压后的引擎根（= Node 解析 @deepseek-ai/* 的根）
├─ .installed                              # 完整性标记，最后写（§4）
└─ node_modules/
   ├─ @deepseek-ai/dsh-web-app/…            # 官方包（经 js/patches 修补后的 lib/）
   ├─ @deepseek-ai/dsh-web-frontend/        # ★ 本方案注入（上游 npm tarball 不含，由 T102 组装时写入）
   │  ├─ package.json                       # 最小清单，见下
   │  └─ dist/                              # S-1a 发布载荷（14 文件），index.html 在 dist 根
   │     ├─ index.html  manifest.webmanifest  favicon*.svg  *.png
   │     └─ assets/index-<hash>.js  assets/index-<hash>.css  assets/fonts/…
   └─ …（其余引擎依赖，按 T102 的扁平 npm 树）
```

注入的 `package.json`（最小清单；`name`/`version`/`type`/`exports` 必须与上游 `apps/web/package.json` 同值）：

```json
{
  "name": "@deepseek-ai/dsh-web-frontend",
  "version": "<dsh 版本，如 0.3.0-rc.4>",
  "type": "module",
  "exports": {
    "./dist/*": "./dist/*",
    "./package.json": "./package.json"
  }
}
```

**`"./package.json"` 导出项是硬要求**：`exports` 存在时未列出的子路径被 Node 拒绝（实测 `ERR_PACKAGE_PATH_NOT_EXPORTED`），上游 `resolveDistIndex` 的 `catch` 会把它变成启动期 `web-app: @deepseek-ai/dsh-web-frontend is not resolvable from this composition`。

运行时流向（无壳参与）：libnode 启动 dsh → `dsh-web-app` 的 `resolveDistIndex()` 从 `node_modules/@deepseek-ai/dsh-web-app/lib/index.js` 出发，按 Node `node_modules` 向上查找 → 命中 `<sha16>/node_modules/@deepseek-ai/dsh-web-frontend/package.json` → `distIndex = <该目录>/dist/index.html` → `FrontendStatic` 以 `dist/` 为 `distRoot` 服务；`/` 返回注入了 `<base href="./">` 的 index，`./assets/…` 相对 URL 落在同一 `distRoot`。壳层与启动器**不传任何新环境变量或参数**，也不感知 dist 存在。

> **「零补丁」口径限定（2026-12-23，t25 入文）**：本方案对 dsh 上游源码零补丁，但组装期 `spike/tools/assemble-engine-flat.py:168-201` 注入一处 NARB CJS shim 产物载荷 `node-addin-require-builtin-android-arm64@0.0.0-spike-shim`（`mode 33188`、product `require-builtin`、backend `nodeabi`、abi `node-v<modules>`、execArgv `--expose-internals`；证据 `spike/evidence/S-2/07-real-engine-boot.txt` §3）。「零补丁」应读作「**源码零补丁 ＋ 一处组装期 shim 注入**」：该注入是 NARB 在 bionic 上的装载必需件，落在引擎包载荷侧、不改 dsh 源码面，也不影响上方「壳不传 env/参数」的边界。

### 3.2 依据

1. 锚点契约是上游代码写死的（§1 引用 `src/index.ts:116-124`），且是唯一配置面；`Config` 无 dist 字段。落成真实包目录是唯一不动上游源码就能命中的方式。
2. 注入包放引擎根 `node_modules/@deepseek-ai/`，Node 解析在上游当前布局（扁平 npm 树）与假设的 pnpm 隔离布局下都能到达引擎根（实测见 §3.4 用例 E），不会被深层 `node_modules` 遮蔽；上游 tarball 不含同名包，不存在版本冲突。
3. 不新增补丁条数：每多一条运行时补丁就多一份随 rc 重锚的负担（与 R2 的维护成本同源），所以把 dist 放进上游原本会找的位置优于加补丁改解析逻辑。
4. 与引擎同目录、同 `<sha16>`、同生命周期：回滚/探针/GC 全部复用既有机制，dist 不会与引擎版本错配（对比被否方案 d）。

### 3.3 被否方案

| 方案 | 否决理由 |
|---|---|
| **环境变量 `DSH_WEB_FRONTEND_DIST` / 新增启动参数**（初稿 §3） | 0.3.0-rc.4 的 `web-app` 不读任何此类变量或参数，不补丁就无效；补丁则要改 `dsh-web-app` 的 `resolveDistIndex`，逐 rc 重锚，且壳/libnode 启动器还要保证 env 透传正确、随 `current` 切换同步更新；env 错配/缺失时的症状是启动报错或白屏。收益为零、风险新增，废弃。 |
| 改上游 `Config` 增加 dist 字段 | 仍需补丁、改上游公开配置面，评审与重锚成本更高；同样废弃。 |
| 引擎根放 `web/`，组装期或安装期再拷贝/软链到 `node_modules/…` | `web/` 本身没有任何代码读取；再拷贝一份要么重复占空间、要么引入「何时拷、失败谁回滚」的第二条时间线；软链违反 PRD §7.1「扁平 npm 树、无符号链接」且被 zip 侧校验拒绝。只保留锚点这一份。 |
| dist 放 APK assets / `files/dsh-home` 共享目录，由壳提供根路径 | 破坏「dist 与引擎同版同生命周期」：旧引擎配新 dist 或回滚后引擎与 UI 错配，症状隐蔽；`<previous>` 目录不再自包含，回滚不是一次指针切换。否决。 |

### 3.4 可行性实测（本机 Node v24.22.3 隔离临时目录探针）

在 `%TEMP%` 临时目录按引擎目录结构放置假包，脚本从 `…/node_modules/@deepseek-ai/dsh-web-app/lib/` 下的 ESM 模块执行 `createRequire(import.meta.url).resolve('@deepseek-ai/dsh-web-frontend/package.json')`，与 `resolveDistIndex()` 同一调用方式（探针已清理）：

| 用例 | 布置 | 结果 |
|---|---|---|
| A | 扁平布局，根 `node_modules/@deepseek-ai/dsh-web-frontend/` 有 §3.1 清单 + `dist/index.html` | `resolved=…\node_modules\@deepseek-ai\dsh-web-frontend\package.json`；`distIndexExists=true` |
| B | 包存在但 `package.json` 无 `exports` | 同样解析成功（无 `exports` 时 Node 允许子路径） |
| C | 包不存在（=当前引擎现状） | `MODULE_NOT_FOUND`（被上游 `catch` 包成启动错误） |
| D | `exports` 只有 `"./dist/*"`、漏了 `"./package.json"` | `ERR_PACKAGE_PATH_NOT_EXPORTED` → 启动错误 |
| E | pnpm 隔离式路径 `node_modules/.pnpm/@deepseek-ai+dsh-web-app@0.3.0-rc.4/node_modules/@deepseek-ai/dsh-web-app/lib/`，桩包只在引擎根 | 仍解析到引擎根 `node_modules/@deepseek-ai/dsh-web-frontend/package.json` |

D 用例证明最小清单的两个导出项缺一不可；C 证明不注入就会停在启动期。

### 3.5 注入执行与归属（T102 `js/build-engine.sh`）

1. 正常完成引擎依赖安装（`npm ci --omit=dev --ignore-scripts` 或 T102 选定的命令）与补丁施加、内联产物生成。
2. **在最后一次包管理器安装之后**，作为组装收尾步骤：写入 `node_modules/@deepseek-ai/dsh-web-frontend/package.json`（版本取自引擎自身 dsh 版本），把 CI 下载的 payload 放进同目录 `dist/`。此后不得再运行会 prune 的 `npm/pnpm install`——否则 extraneous 包被清掉，锚点消失（CI 自检与运行时探针双保险）。
3. 打 zip 之前跑锚点自检（在组装后的引擎目录上，不启动引擎）：
   - 从 `node_modules/@deepseek-ai/dsh-web-app/lib/` 目录解析 `@deepseek-ai/dsh-web-frontend/package.json`，断言解析结果位于本引擎目录的锚点路径，且 `dirname(manifest)/dist/index.html` 存在；
   - 断言 stub `version` == `js/engine/package.json` 中 `@deepseek-ai/dsh` 的版本 == ledger 目标版本；
   - 断言 `dist/` 内无 `*.map`、无 `preview.html`、无 `preview/`；文件数/字节/摘要等于 `dist-manifest.json`；`index.html` 中每个 `./…` 引用的本地资源都存在。
4. 自检全过后才冻结 engine.zip；任何一项失败则打包 job 失败，不产出引擎件。

## 4. D2 · staging 原子移动：dist 随 `<sha16>` 整目录一次 rename

### 4.1 决定

- **dist 不单独原子移动**：它在暂存树里就位于最终安装路径 `files/engine-staging/<sha16>/node_modules/@deepseek-ai/dsh-web-frontend/dist/`，整棵 `<sha16>` 树一次 `rename` 移入 `files/engine/<sha16>`。原子性粒度 = 整个引擎树；不存在「引擎已就位但 dist 还在拷」或「dist 就位而引擎半包」的中间态。
- **`current` 采用普通记录文件**（PRD §7.2 允许「符号链接/记录文件」）：`files/engine/current` 内容为一行 `<sha16>` + `\n`。理由：普通文件 + `rename` 在同分区上各 Android 文件系统语义一致、可 fsync、可直接读取校验且无需解析软链；不引入软链目标悬空的恢复分支。
- **rename 只允许成功或失败，不允许降级**：源 `files/engine-staging/<sha16>` 与目标 `files/engine/<sha16>` 都在 app `filesDir`（如 `/data/user/0/<pkg>/files/`）下，同挂载点。实现用 `Files.move(src, dst, StandardCopyOption.ATOMIC_MOVE)`；抛 `AtomicMoveNotSupportedException`/`EXDEV` 或目标已存在时**失败退出**，绝不退回「逐文件 move / 递归拷贝到目标目录」。暂存根放 `cacheDir`、外部存储属配置错误，安装前置检查直接拒绝。

### 4.2 暂存与安装顺序（PRD §7.2 步骤 5–9 的落地细节）

| 序 | 动作 | 要点 |
|---|---|---|
| 1 | 清理同名暂存 | 解压前若 `files/engine-staging/<sha16>` 已存在（上次崩溃残留）先删除；解压只写 staging，**任何情况下不直接解压到 `files/engine/`**。 |
| 2 | 解压与条目校验 | 承接步骤 4 的 zip-slip/符号链接/大小上限检查；解压后得到含 dist 锚点的完整暂存树。**来源区分**：首发从 APK 内嵌出厂 `engine.zip`（只读 `assets`）解压，校验出厂来源完整性，不联网下载引擎；M3 OTA 才从下载缓存取升级包。两者共用同一暂存/校验/原子切换规则，不另造一条 dist 路径。 |
| 3 | 暂存校验 | ① `node_modules/@deepseek-ai/dsh-web-frontend/package.json` 存在、JSON 合法、`exports` 含 `./package.json` 与 `./dist/*`、`version` 与清单一致；② `dist/index.html` 存在，其中引用的本地资源齐全；③ `dist/` 文件集合与摘要 == 清单 `dist.sha256`/`dist.files[]`（无 `.map`/`preview*` 混入）；④ 引擎包清单/`.installed` 内容所需字段齐备。任一失败 → 删除 staging，终止。 |
| 4 | 落盘 | 对暂存树内全部普通文件 fsync；自底向上 fsync 各目录（Android/Linux 用只读 fd 的 `fsync`，实现归 T103）。 |
| 5 | 原子移动 | `rename(files/engine-staging/<sha16>, files/engine/<sha16>)`；目标必须不存在（已存在分支见 §4.3）。成功后 fsync 父目录 `files/engine/`。 |
| 6 | 写 `.installed`（最后） | 在 `files/engine/<sha16>/` 内写 `.installed.tmp`（内容至少含 `sha16`、`engineVersion`、`dist.version`、`dist.sha256`、`installedAt`）→ fsync 文件 → rename 为 `.installed` → fsync `<sha16>/` 目录。`.installed` 存在 = 该目录是完整可用的已安装版本；它由**最后一个动作**产生，此前任何崩溃都不会留下带标记的半成品。 |
| 7 | 兼容预演 → 提交 | 预演（旧/新 profile bundle 与插件清单，PRD §7.2 步骤 6）通过后，切换前把升级状态（目标 `<sha16>`、旧 `<sha16>`、阶段）落盘 fsync；然后写 `files/engine/current.tmp`（内容 `<sha16>\n`）→ fsync → `rename(current.tmp, current)` → fsync `files/engine/`。`current` 只能指向带合法 `.installed` 的目录。 |
| 8 | 探针 | 以新引擎启动一次无会话实例，PRD 约定超时 45s；除 `webserver/ready` + bridge hello + `android/host/state` ok 外，**必须包含前端挂载断言**（§7）：带令牌 `GET /` 期望 200 且 body 是带 `<div id="root">` 的 index 页面，并取一个 `./assets/…` 哈希资源期望 200。 |
| 9 | 收尾 | 成功 → 标记状态稳定 → GC：保留 `current`、1 份 `<previous>`、出厂引擎，删除其余旧目录与 `engine-staging/*` 残留。失败 → 先杀新引擎，再把 `current` 原子重写回旧 `<sha16>`（旧目录全程只读未动），记录 `lastError`（含日志尾 200 行），UI 显示「已回滚」。 |

> 与初稿/计划的对齐：初稿 §4 写「增量判定取 sha256(libnode 产物清单 + dist 文件清单) 前 16 位」，本定稿保留该定义，只固定 dist 侧输入格式（§5.3）；序列化实现归 T102，同一输入必须恒得同一名字。计划页 §4.2 步骤 5 写「rename 进 files/engine/<sha16> → 写 .installed」，本表 step 5→6 与之同序；PRD「`.installed` 最后写」同样满足。

### 4.3 崩溃 / 异常矩阵与恢复

`current` 永远指向一个带 `.installed` 的完整旧版本，直到 step 7 原子切换；step 8 探针失败由 step 9 原子回滚。恢复判据 = `current` + `.installed` + staging 三态 + 切换前落盘的升级状态。

| # | 崩溃/失败时点 | 磁盘状态 | 恢复动作 | 对旧引擎 |
|---|---|---|---|---|
| F1 | （M3 OTA）下载中断 / 校验失败 | 仅 `cache/dl` 或临时文件 | Range 续传或丢弃重下；不触碰 `engine/`、`engine-staging/`。**首发出厂包不适用下载中断**；出厂包读取/校验失败则报诊断、不切换 `current`，不退回联网下载分支 | 无影响 |
| F2 | 解压中崩溃、磁盘满、暂存校验失败 | `engine-staging/<sha16>` 部分/不完整树 | 启动恢复清空 `engine-staging/*`；重新安装从头解压 | 无影响 |
| F3 | fsync 失败 | 仅 staging | 终止安装、删 staging；不 rename | 无影响 |
| F4 | step 5 rename 失败（非原子文件系统、跨分区、权限） | 仅 staging 完整；目标不存在 | 报可读错误并终止；不降级拷贝、不重试非原子路径 | 无影响 |
| F5 | step 5 之后、step 6 完成前崩溃（含写 `.installed.tmp` 中途） | `files/engine/<sha16>` 存在但无 `.installed`；可能残留 `.installed.tmp` | 无 `.installed` 的目录不可被 `current` 指向；恢复/GC 删除该目录并清理 `.installed.tmp`，按需重新暂存 | `current` 仍指旧版 |
| F6 | step 6 完成、step 7 切换前崩溃 | 新版目录完整带 `.installed`，`current` 仍为旧版，升级状态停在「已暂存」 | 凭升级状态从 step 7 续跑（无需重下）；若判为过期候选，GC 可删新版目录 | `current` 仍指旧版 |
| F7 | step 7 写 `current.tmp` 中途崩溃 | `current` 仍是旧值；残留 `current.tmp` | 忽略并删除 `current.tmp`；`current` 旧值有效 | 正常启动旧版 |
| F8 | step 7 `rename(current.tmp, current)` 后、探针完成前崩溃 | `current` 要么旧值要么新值（原子 rename，无第三态）；两目录都带 `.installed`；升级状态记有「待探针」 | 若 `current` 仍旧值：按状态续跑探针或留在旧版；若已是新值：启动前先复验 `.installed` 与摘要，再重跑探针，失败走 F10 回滚 | 旧目录完整在位 |
| F9 | 安装前 `files/engine/<sha16>` 已存在 | ① 带 `.installed` 且清单摘要一致：视为已安装，删 staging，直接进 step 7/8（幂等）；② 无 `.installed`：按 F5 残渣删除后重试一次 rename；③ 带 `.installed` 但摘要不符（损坏/被改）：**失败报错，不覆盖、不选为候选** | 同左 | 若旧版正是该目录（异常态），不删除、按损坏上报 |
| F10 | 探针失败（新引擎起不来 / 超时 / `/` 404 / 资源缺失 / bridge 失败） | `current` 已为新版，`<previous>` 完整 | 按 step 9：杀新引擎 → 原子重写 `current` 回旧 `<sha16>` → 记 `lastError` → UI「已回滚」；新版目录留作诊断、下次成功升级后 GC | 切回后与升级前逐字节相同 |
| F11 | 成功提交后、GC 前崩溃 | 多出旧目录与 staging 残留 | 下次启动 GC 只删「非 current、非 `<previous>`、非出厂」目录与 `engine-staging/*` | 无影响 |
| F12 | 回滚时重写 `current` 本身失败（如恰好写满） | 升级状态仍记「待探针/目标新版、旧版=…」 | 恢复流程以升级状态为准重试回滚，不把未通过探针的新版当稳定态；实现需保证升级状态先于 `current` 切换落盘（step 7） | 恢复后回旧版 |

### 4.4 被否做法

- 直接解压/逐文件写入 `files/engine/<sha16>/` 再补 `.installed`：暴露半成品目录，崩溃后残留无法与合法版本区分，且没有原子边界。否。
- 先装引擎、再把 dist 单独 move/copy 进 `node_modules/@deepseek-ai/dsh-web-frontend`：多出一条时间线与崩溃窗口（引擎已安装但 dist 未到 → 启动 404），回滚也要回滚两处。否。
- `current` 软链指向 `engine-staging/<sha16>` 或跨目录拼接：破坏「`engine-staging` 只是暂存、GC 只清 staging」的边界，软链与 GC/rename 交互复杂。否。
- rename 失败时降级为跨分区拷贝/递归 move：正是要避免的非原子路径。否。

## 5. D3 · CI job 归属：发布工作流中的独立 `build-dsh-web-dist`

### 5.1 决定

- **仓库**：本仓库（`repo`，移动端工程仓）。上游 `dsh-src` 只作为被检出的只读源码，我们的 CI 不改上游仓库、不等上游发包。
- **工作流**：新建 `.github/workflows/release-engine.yml`（现有 `engine-ledger.yml:108` 注释已预告这个名字），归属引擎发布线（T102 先落 `build-dsh-web-dist` + `build-engine` dry-run，T501/M5 接 `publish`）。现有 `engine-ledger.yml` 继续负责 PR/定时的台账门禁与 `ledger` 报告；发布工作流内的打包先决条件是台账 PASS（复用 `tools/dsh-upgrade-ledger.mjs`，或由 T501 将其抽为可复用 workflow），台账不 PASS 不得出包。
- **job 拓扑**：

  ```
  release-engine.yml (workflow_dispatch；T501 再加 release tag 触发)
  ├─ ledger                台账门禁（PASS 才放行打包）
  ├─ build-dsh-web-dist    独立 job：检出锁定上游 commit → 构建链 → 发布载荷筛选 → 摘要/清单 → 上传 artifact（与 ledger 并行）
  ├─ build-engine          needs: [ledger, build-dsh-web-dist]：下载 dist artifact → 复核 → npm ci/补丁 → 注入锚点 → 自检 → engine.zip
  └─ publish               (T501/M5) 发布 engine.zip + dist 发布载荷归档
  ```

- **不在哪里**：不塞进 `build-engine` 内部（见 §5.5），不放 `engine-ledger.yml` 的 `ledger`/被禁用的 `engine-dryrun` 里。

### 5.2 `build-dsh-web-dist` job 契约

| 项 | 约定 |
|---|---|
| runner / 工具链 | `ubuntu-24.04`（与现有 ledger job 一致）；Node 24.22.3；pnpm 11.28.5（与 `pnpm-lock.yaml` 匹配）；pnpm store 缓存键 = lockfile 哈希 + 上游 commit。 |
| 输入 | 上游 dsh commit/tag（默认取台账锁定的候选版本，`workflow_dispatch` 可覆盖候选 commit）；构建适配脚本（版本化在本仓库，由 T102 入仓）。 |
| 步骤 | ① 检出本仓库 + 干净检出上游源码到固定 commit；② 安装依赖（缓存命中可离线）；③ 按 §2.2 构建链构建 dist；④ 按 §2.3 筛出发布载荷到 `payload/dist/`；⑤ 生成 `dist-manifest.json`（`dshVersion`、`upstreamCommit`、`algorithm`、`digest`、`files[] = {path, bytes, sha256}`，路径相对 `dist/`、升序）；⑥ 重算一次摘要核对清单自洽并上传。 |
| 输出（job outputs） | `artifact-name` = `web-dist-<dsh-version>-<dist-sha8>`；`dist-digest` = 完整 64 位 hex；`dist-sha8`。通过 `$GITHUB_OUTPUT` 传递。 |
| artifact | `actions/upload-artifact@v4`，名同 `artifact-name`，内容 = `dist/**`（安装布局即 `dist/…`）+ `dist-manifest.json`；`retention-days: 90`（同一次运行的 `build-engine` 用 `actions/download-artifact` 按名下载）。 |
| 失败语义 | 构建失败、引用资源缺失、载荷含 `.map`/`preview*`、摘要自洽失败 → job 红；`build-engine` 不启动；不产出任何引擎发布件。 |
| 不做什么 | 不修改 npm 上的 dsh 包、不给引擎打补丁、不做引擎 zip、不发布。 |

### 5.3 摘要（sha）定义与传递链

**规范格式（T102 按此实现，CI 与引擎侧共用同一实现/同一份清单）：**

- 单文件摘要 = 文件字节的 SHA-256 小写 hex。
- 规范清单行 = `<sha256>  <bytes>  dist/<相对路径>\n`（两个空格分隔；`<相对路径>` 用 `/`、不含 `dist/` 前缀，在清单中带 `dist/` 前缀；全部行按 `dist/<相对路径>` 的 UTF-8 字节序升序排列，不含 `package.json`、`dist-manifest.json`）。逐行拼成 UTF-8 字节串。
- `distPayloadDigest = SHA-256(规范行字节串)` 小写 hex；`dist-sha8` = 前 8 位 hex。
- 引擎目录名 `<sha16>`：沿用初稿定义 `sha256(libnode 产物清单 + dist 文件清单)` 前 16 位；注入后的 dist 以安装路径 `node_modules/@deepseek-ai/dsh-web-frontend/dist/<相对路径>` 计入引擎产物清单。dist 任一文件变化 → `distPayloadDigest` 变 → `<sha16>` 变 → 新目录、走升级流程。

**传递与复核：**

1. `build-dsh-web-dist` 产出 artifact 名、`dist-digest`、`dist-sha8` → job outputs（同时 `dist-manifest.json` 随 artifact）。
2. `build-engine` 的 `needs` 同时拉入 `ledger` 与 `build-dsh-web-dist`；用 `needs.build-dsh-web-dist.outputs.artifact-name` 下载。
3. `build-engine` 独立复核：对下载的 `dist/**` 重算规范清单与 digest，必须等于 `needs.build-dsh-web-dist.outputs.dist-digest`；`version` 必须等于引擎正在打包的 dsh 版本与台账目标版本；文件集合必须等于 `dist-manifest.json`；随后才写 stub 并拷入锚点（§3.5）。
4. engine.zip 封包后登记（引擎清单/发布记录）：`dist.version`、`dist.sha256`、`dist.sha8`、`dist.artifact` 以及 engine.zip 自身 sha256（PRD §7.3 清单已有 zip 摘要）。T307 版本卡、T308 兼容矩阵、诊断导出只读清单，不自行计算。
5. 失败处理：digest/版本不符 → `build-engine` 失败且不产 engine.zip，要求重跑 `build-dsh-web-dist`；严禁跳过校验或手改 engine.zip。

### 5.4 保留策略

- Actions artifact `retention-days: 90` 只服务同次运行的下游 job 与排障；GitHub artifact 会过期，**不是**持久归档。
- 持久归档：`publish`（T501）把同一载荷打成 `web-dist-<dsh-version>-<dist-sha8>.tar.gz` 作为引擎 Release 的 release asset 随版本发布，并维护**最近 4 个引擎已发布版本**的 dist 归档；发布新引擎时清理超过 4 版的旧 dist asset。
- 重建幂等：工具链固定后同 commit 同输入应得同 digest；若跨 runner 出现 digest 漂移（指纹约束，见 §8），视为新的内容寻址产物，发布门只认 `dist-manifest.json` 中记录的那一个 digest，不允许同一引擎版本挂两个 digest。

### 5.5 为什么独立 job，而不是塞进引擎组装 job 或上游 CI

- **耗时与缓存**：dist 构建需要完整 dsh workspace 依赖安装 + host/client 多 face 构建（S-1a 实测四步合计约 140s、尚不含依赖安装，CI 冷缓存更久），与引擎组装的 `npm ci` 依赖面不同；独立后可按上游 commit + lockfile 缓存 pnpm store，dist 可单独重跑而不重打引擎包。
- **失败隔离**：dist 失败不应产出半个 engine.zip；两个 job 各自红灯，归因清晰（上游 rc 破坏构建链 vs 引擎补丁/组装失败）。
- **同一产物多路复用**：同一 `web-dist-<version>-<sha8>` 可被多次 `build-engine`、不同架构/重打、发布归档复用；摘要进引擎清单有单一来源。
- **为什么不由上游 CI 出**：上游发布的 npm 包不含 dist（§1）；我们需要的 14 文件发布载荷、版本锁定与 `products/ui` 口径由本仓库决定；若未来上游官方发布带 dist 的包，可改为消费官方产物+校验 digest，属后续优化，不是当前前提。
- **为什么不做进 `ledger` job**：`ledger` 是 PR 触发的台账门禁（含 `pull_request` 路径过滤与 `always()` 报告上传），职责是判定；把分钟级构建塞进去会拖慢每次补丁/台账 PR，且 PR 来自 fork 时 secrets/缓存语义不同。因此同工作流、并列 job、`build-engine` 以 `needs` 汇合门禁与产物。

## 6. 升级、增量与生命周期

- **版本锚定**：dist 与引擎同源同版；`dist.version`/`dist.sha256` 进引擎清单与 `<sha16>` 指纹（§5.3）。
- **升级粒度**：dist 有任何字节变化 → `dist-sha8` 变 → `<sha16>` 变 → 目录名变 → 按既有 9 步流程安装新引擎（`<previous>` 保留 1 份 + 出厂引擎）。首版引擎即按本方案携带 dist 出包；不存在「先不带 dist、以后再补」的无 dist 引擎发布态。**D-3 A 后**：首发出厂的那份带 dist 完整 `engine.zip` 随 APK `assets` 内嵌，首次装载它本身不走在线下载；之后的引擎发布/升级仍走 OTA 9 步。内嵌不改变「dist 不单独热更、随整棵 `<sha16>` 同进同退」，也不产生第二份壳可替换的 dist。**体积（t14 主机实测，非成品 APK）**：双 ABI libnode 均 strip 已 224,391,424 B，超 plan 220 MB（十进制）触发线；是否首发仅内嵌 arm64 为待用户确认的 U-1，本方案不代拍板、不把触发线自动当作已选首启下载。
- **不做 dist 单独热更**：dist 与引擎二进制（含 host Web 平面、client bundle、桥协议）同生命周期；单独更 dist 会出现 UI 与 host/插件版本漂移，症状隐蔽（缺 chunk、白屏、协议不符），且需要第二套签名/回滚机制。收益小于复杂度，否决。
- **回滚**：`<previous>` 目录自带 `node_modules/@deepseek-ai/dsh-web-frontend/dist`；回滚 = `current` 指回旧 `<sha16>` 并重启引擎，UI 与引擎一起回退，WebView 重新加载旧引擎页面即得到旧版前端；不涉及任何 dist 文件的复制或删除。
- **GC**：只保留 `current`、1 份 `<previous>`、出厂引擎；清理其余版本目录与 `engine-staging/*` 残留；绝不删除带 `current` 指向的目录。

## 7. 失败模式速查（构建 / 打包 / 运行）与探针补强

| 阶段 | 失败模式 | 检测点 | 结果 / 处置 |
|---|---|---|---|
| 构建 | 上游 commit 拉取失败、依赖安装/构建链失败、适配失效（vite/rolldown 报错） | `build-dsh-web-dist` 步骤 | job 红，无 artifact，发布阻塞；修构建适配并重跑 |
| 构建 | `index.html` 引用的资源缺失、产物混入 `.map`/`preview*`、摘要自洽失败 | job 内筛选后自检 | job 红，无 artifact |
| 打包 | artifact 下载失败 / digest、版本不符 / 清单与文件不符 | `build-engine` 复核 | job 红，不产 engine.zip |
| 打包 | 注入顺序错（之后又跑 prune 安装）、stub 清单漏导出项 | 锚点自检（§3.5，不启动引擎即可发现解析失败/404 根因） | job 红，不产 engine.zip |
| 运行 | 锚点包缺失/清单非法/`exports` 漏 `./package.json`（如 zip 被裁剪） | 安装时暂存校验 + 启动时 `resolveDistIndex` 抛错 → 探针失败 | 启动失败即探针失败 → 回滚旧版（F10）；新版目录留诊断 |
| 运行 | 锚点可解析但 `dist/index.html` 缺失/损坏/被截断 | **仅靠 `webserver/ready` 发现不了**（§1：请求期才读盘）→ 依赖探针的 HTTP 挂载断言 | 探针失败 → 回滚（F10） |
| 运行 | index 在但某个哈希资源缺失/404（zip 截断、筛选误删） | 探针至少取一个 `./assets/…` 资源 + 服务端对 dist 文件逐个存在性检查；CI 用 `dist-manifest.json` 核对 | 同上；CI 侧在出包前拦截最好 |
| 运行 | 部分载荷来自错误版本（混装） | digest 复核 + engine.zip sha256 + 暂存校验 | 拒绝安装/回滚 |
| 运行 | WebView 缓存旧资源 | 资源文件名内容哈希（`index-<hash>.js`/`.css`）、index 由当前引擎返回 | 回滚或升级后新 index 引用新哈希名，不串版；无需额外处理 |

**探针补强（对 T305/T103 的硬要求）**：计划（`knowledge-base/plan.html` §4.2 步骤 8）的 `webserver/ready + bridge hello + android/host/state ok` 只证明引擎与桥起来了，**不能证明 dist 被正确服务**。必须在探针中加入：
1. 用探针已有的鉴权方式 `GET /`，断言 HTTP 200 且响应体包含 `<div id="root">`（当前 `index.html` 的根节点；同时说明不是 404 页面）；带 `<base href="./">` 说明命中了 `FrontendStatic` 的 index 渲染路径。
2. 从返回的 index 中取至少一个 `./assets/…` 脚本或样式 URL，`GET` 断言 200 且非空（哈希资源按 `frontend-static` 规则匿名可取）。
3. 该检查挂在 step 8 探针超时（45s）预算内；失败与引擎启动失败同等对待（step 9 回滚）。T309 演练须包含「删掉锚点 dist 后升级必须被探针拦下并回滚」的用例。
4. **实现载体（t62 落仓）**：`engine/tools/t103-assert.py`（正例模式＝上述 1+2 的可执行断言：token 鉴权链 303+set-cookie → 200、index 含 `<div id="root">` 与 `<base href="./">`、`./assets/…` 引用 GET 200 非空；负例模式＝证明断言非空转：无 token 401、缺资源 404、错误期望集内容断言逐条红），对真实引擎实测双模式全过，证据见 `spike/evidence/T103-HARNESS/`。骨架不含静态文件服务器替身——鉴权链（303+set-cookie）静态服务器给不出，断言本身即「引擎挂载而非静态服务器」的判别器。

## 8. R2 关闭与残余约束

- **R2（每次引擎升级都要重建 dist → 定稿前阻塞升级链路）：✅ resolved（2026-12-22，本文件 v1.0）**。关闭依据：
  1. 归属与自动化路径已定：dist 由 `release-engine.yml` 的 `build-dsh-web-dist` 从锁定上游源码构建（D3、§5），与引擎发布同一条流水线，不再依赖人工找构建机。
  2. 挂载方式已定且经源码核实+Node 实测（D1、§3）：零上游补丁，不随 rc 增加重锚负担。
  3. 生命周期已闭环（D2、§4、§6）：随整目录原子安装、探针可发现缺 dist、失败回滚旧版自带旧 dist。
  4. 产物可追溯：artifact 内容寻址 + release 归档保留最近 4 版（§5.4），`dist.version/sha256/sha8` 写入引擎清单。
  5. 剩余工作为实现项（T102/T103/T305/T501 按 §9 落地），不属于方案未决；本卡只负责定稿。
- **残余约束（原初稿「R3 衍生」，不占看板 R3 编号）——指纹稳定性**：`<sha16>`/artifact 名依赖 dist 内容摘要；同源码同工具链应产出同字节，否则同一版本出现多个 digest 会造成重复升级/无法复现。约束：CI 固定 Node/pnpm 版本与 lockfile，构建只在一处（`build-dsh-web-dist`）产出，摘要以 `dist-manifest.json` 为准；换工具链/升级依赖后的重新构建按新产物对待，重新走台账与发布。
- **上游锚点漂移监控**：若未来 rc 改掉 `resolveDistIndex` 的解析方式，`build-engine` 的锚点自检会先红（或探针 HTTP 断言失败），届时再评估是否改落点或新增补丁；当前 0.3.0-rc.4 基线成立。

## 9. 落地清单与验收（给下游卡）

| 卡 | 要落地的内容 | 验收（可检查） |
|---|---|---|
| T102（engine 组装 + CI） | `release-engine.yml` 的 `build-dsh-web-dist`；引擎组装脚本注入锚点包（stub + dist）与自检；构建适配版本化；写 `dist-manifest.json`；引擎清单写 `dist.*`。**D-3 A 追加交付约束**：最终出厂产物须成为随 APK `assets` 内嵌的 `engine.zip`（APK 组装/内嵌路径归 T102 实现范围；当前仅 `engine/build-engine.sh` 草案与干跑夹具，尚未产正式包或 APK） | CI 从锁定 commit 干净构建发布载荷与摘要；组装出的引擎目录中锚点自检通过；digest/版本复核失败时 job 红；artifact 名与 outputs 正确。内嵌 APK 的装配与首装校验待实现/实测，不预填结果 |
| T103 / T301（安装、指针、恢复） | 按 §4.2 实现暂存校验、fsync、ATOMIC_MOVE 整目录 rename、`.installed` 最后写、`current` 记录文件、GC、恢复矩阵。**D-3 A**：T103 首启装载/校验/解压 APK `assets` 内出厂包并进入同一安装流程，不实现首启下载；T301 的联网下载安装/回滚继续服务 M3 OTA，并保护出厂引擎不被 GC | 注入故障演练覆盖 F2–F12：任一崩溃点后 `current` 要么旧版完整要么新版完整，无半成品被选中；跨分区/不支持原子移动时失败不改 `engine/`；`engine-staging/<sha16>` 不残留进 `files/engine/`。离线首启、首次解压耗时/空间、回退到出厂引擎待真机/成品实测 |
| T305（探针回滚） | 探针加入 §7 的 HTTP 挂载断言 | 人为移除 `dist/index.html` 或删一个哈希资源 → 升级必须被探针拦下并自动回滚显示「已回滚」；完整包探针通过 |
| T307（版本卡）/ T308 | 版本卡显示 `dist.version`（必要时前 8 位摘要）、诊断导出带 dist 三元组 | 字段来自引擎清单，不在壳内硬编码版本 |
| T501（发布） | `publish` 归档 `web-dist-<version>-<sha8>.tar.gz` 为 release asset，保留最近 4 版；engine 清单随发布登记 dist 三元组 | 连续 5 个版本发布后，最老 dist 归档被清理，最近 4 版可下载且 digest 可复核 |

## 10. 未决项

无未决设计项。初稿 §6 三项已分别由 D1 / D2 / D3 定稿；R2 已关闭。D-3/D-4 口径已由用户于 2026-12-23 拍板并按本文件顶部同步。实现阶段的开放点（具体字段名、脚本路径、CI 细节、APK `assets` 内嵌的实际目录/装配脚本位置）由对应下游卡在实现时决定，受本文件约束；首发 ABI（U-1）仍待用户确认，不属本方案设计未决。
## 11. 装载布局设计（T103 · 设计草案，未经真机验证）

> **口径声明**：本节全部为设计草案，基于主机侧证据（ELF 段对齐断言、体积账）与 Android 官方文档口径，**未在真机/模拟器实测**。每项标注证据等级；标「未实测」处不得预填结果。

### 11.1 APK 内文件布局

| APK 内位置 | 内容 | 通道 | 权限/对齐 |
|---|---|---|---|
| `lib/<abi>/libnode.so` | strip 档 libnode（stored 或 deflate 由 U-3 定） | 原生库通道（APK lib/） | 16 KB 页对齐（p_align=16384，EA 段断言见 `spike/evidence/D3-EMBED/README.md`）；stored 档 linker 直接从 APK mmap，deflate 档安装时解包到 `/data/app` |
| `lib/<abi>/libc++_shared.so` | NDK r30 sysroot libc++ | 同上 | 同上 |
| `assets/engine/engine-<version>-<engineSha16>.zip` | 引擎 JS payload（t4 `engine-pack.mjs` 产物，31 条目确定性 zip） | assets 通道，首启解包 | 只读；sha256 落 `apk-embed-manifest.json` |
| `assets/engine/apk-embed-manifest.json` | 装配清单（nativeLibs[].{abi,path,sha256,sizeBytes,align16k} + engineZip 三元组） | assets 通道 | 壳读取 |

### 11.2 首启装载流程（壳侧）

1. 读 `assets/engine/apk-embed-manifest.json`，校验 `engineZip.sha256` 与 APK 内 zip 实际摘要一致；不一致 → 拒绝装载并上报（不静默降级）。
2. 解包 `engine-*.zip` → `no_backup/engine/<engineSha16>/`（U-3：`no_backup/` 与 `files/` 解包目标待用户拍板——`no_backup` 不占备份空间、不需 WRITE_EXTERNAL，`files/` 走 SAF 可被用户备份但首启耗时与权限路径不同）。
3. 解包产物按 §4.2 同一安装流程：`engine-staging/<sha16>` 暂存 → 校验 → fsync → ATOMIC_MOVE 整目录 rename → `.installed` 最后写 → `current` 记录。**解包+安装合计耗时未实测**，百 MB 级解包按主机 deflate 速度估算仅供排期，不作实测值。
4. 失败回滚：解包/校验任一失败 → 删除半成品 staging，`current` 不改，壳回退到上一版或报「引擎不可用」；出厂引擎（APK 内 zip）永远存在，不会被 GC 误删（T301 的 GC 只动 `files/engine/` 旧版）。

### 11.3 exec/mmap 对照（证据等级标注）

- `/sdcard` noexec：**已实测**（R4，模拟器证据）——APK 内 zip 解包到 scoped storage 路径后 exec 不可用，故 native 必须走 lib/ 原生通道而非「解包到 /sdcard 再 dlopen」。
- `/data/app` mmap（stored 档）：**官方口径**（Android 10+ linker 从 APK 页对齐 mmap，未实测本产品）。
- `extractNativeLibs=true`（deflate 档）：安装时解包，**未实测**；Android 10 以下另有 dex2oat 注意（官方文档口径）。
- app 进程 dlopen libnode 是否仍需 liblog shim（R4 遗留）：**未实测**。

### 11.4 与体积账的关系

体积结论见 `spike/evidence/T103-size-accounting/account.md`（可重算，`account.mjs` 重跑出账、入库快照）：双 ABI stored 超 220 MB 硬线（实测上界 271,340,248 B / 123.3%，代理下界 243,361,488 B / 110.6%）；单 ABI stored strip-unneeded 121,680,744 B 可行。**双 ABI + 体积兼得的唯一解是 AAB per-abi split**——装载布局本身两档通用，差异只在 APK 装配通道（stored vs deflate），由 U-3 拍板（提请单：`spike/evidence/T103-size-accounting/U-3-decision.md`）。

## 12. build-engine 接口变更点（T103 · 字段级，对着 t4 产物）

> 对照对象：`engine/build-engine.sh`（t4 草案 + t14 apk-embed 扩展）、`engine/tools/engine-pack.mjs`（t4，零改动目标）、`engine.zip` manifest 八项（t4：version / engineSha16 / files / archiveSha256 / …）。**engine-pack.mjs 与 manifest 八项契约不变**——APK 装配是 build-engine.sh + 装配脚本的增量，不动确定性打包核心。

| # | 变更点 | 字段级契约 | 状态 |
|---|---|---|---|
| 1 | `--layout apk-embed` 分支 | build-engine.sh 现有 flag（t14 已加）；该分支在 engine-pack 封包**之后**调用 `engine-apk-embed.mjs`，把 `prebuilts/<abi>/libnode.so` + `runtime-libs/<abi>/libc++_shared.so`（t14 `--runtime-libs` / `--abis` flag）复制进 APK staging，产出 `apk-embed-manifest.json` | t14 已实现（`engine/tools/engine-apk-embed.mjs`） |
| 2 | `apk-embed-manifest.json` schema | `nativeLibs[]`：{abi, path（APK 内相对路径 `lib/<abi>/<file>`）, sha256, sizeBytes, align16k（布尔，ELF LOAD 段 p_align=16384 断言结果）}；`engineZip`：{path `assets/engine/engine-<version>-<engineSha16>.zip`, sha256, sizeBytes}；`version` | t14 已实现；壳按此清单装配与校验 |
| 3 | engine.zip → APK 装配载荷契约 | engine.zip **只含 JS payload**（31 条目，t4 口径），native **不进 zip**（走 lib/ 原生通道）；装配 = engine.zip + nativeLibs + 壳资源三元组，engineSha16 仍是唯一版本锚（与 manifest `engineSha16` 一致） | t4 + t14 已实现 |
| 4 | stored / deflate 两档装配差异 | stored：APK zip entry method=0（未压缩）+ 页对齐 padding，壳 `useLegacyPackaging=false`；deflate：method=8，`extractNativeLibs=true`，安装解包。**两档 APK 内容同、通道不同**，体积账见 §11.4 | 待 U-3 拍板后实现 |
| 5 | 首启解包契约 | 壳读 apk-embed-manifest → 校验 engineZip.sha256 → 解包到 `no_backup/engine/<engineSha16>/`（U-3 定 no_backup vs files）→ §4.2 同一安装流程 → `current` 指向；sha 不一致拒绝装载 | 待壳卡实现 |
| 6 | CI 侧 | `release-engine.yml` 的 build-engine job 产 engine.zip + apk-embed-manifest.json 两个 artifact；publish job（T501）归档时登记 dist 三元组 + engineSha16 | t4 骨架已落，apk-embed manifest artifact 待接线 |

**不变项**（t4 契约，APK 装配不得破坏）：engine.zip 条目排序/时间戳/权限/UTF-8 flag 规范、manifest 八项、engineSha16=sha256(清单规范行+注入 dist 规范行) 前 16 位、封包后内置解析器回读校验、负例 fail-closed。
