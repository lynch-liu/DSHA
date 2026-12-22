# S-1a 证据 · dsh 源码构建前端 dist

日期：2026-12-22 · 构建机：Windows（Node v24.22.3，pnpm 11.28.5，dsh 源码 checkout `C:\LOCAL\DSHA\dsh-src`，官方 HEAD 克隆 `apps/cli`）

## 结论

**dist 构建成功，解除 S-1 硬阻塞。** `apps/web/dist/index.html` 存在，6 个引用资源（manifest、图标 ×2、JS、CSS、favicon ×2）全部在 dist 内解析成功；`preview.html` 引用的 bootstrap/worker chunk 同样齐全。共 20 个产物文件。

## 构建命令序列（实测可用）

构建链 = workspace lib 产物 → 前端 dist。`pnpm run build` 的 web 部分依赖各 workspace 包的 `lib/`，须先完成 lib 构建：

```sh
# 0) 依赖（离线安装；online registry 在构建沙箱不可达）
pnpm install --offline --ignore-scripts --force

# 1) Host 侧 lib 产物（tsc 类型 + tsdown bundle）
tsc-compat -b tsconfig.host.json            # ≈ 96.8s，产出各包 lib/types/**
tsdown --config-loader native               # ≈ 23.7s，产出各包 lib/index.js（host lib 由 tsdown 生成，tsc 只产 types）

# 2) Client 侧 lib 产物（各 client 插件包的 lib/client.js）
tsdown --config-loader native --env.DSH_BUILD_FACE client   # ≈ 19.1s，EXIT=0

# 3) 前端 dist（apps/web，vite build）
node build-web-runner.mjs                   # ≈ 0.9s（vite 构建本体 519ms），EXIT=0
```

`build-web-runner.mjs`（构建根，git 之外）绕过 vite CLI 的配置打包：沙箱禁止 esbuild 以管道 stdio spawn 子进程（`spawn EPERM`，vite 打包 TS 配置必经之路），故用 Node 24 类型剥离直接 `import` `apps/web/vite.config.ts`，以 `configFile:false` + `build.minify:'oxc'`（rolldown 内置压缩器，不经 esbuild）调 vite `build()` API。

## 沙箱适配记录（复现前置）

离线 pnpm 安装后两处平台产物 junction 缺失，逐个补齐（脚本 `repair-bindings.ps1`，linked=5，其余已存在）：

- `node_modules/vite/node_modules/rolldown/node_modules/@rolldown/binding-win32-x64-msvc` ← store `@rolldown+binding-win32-x64-msvc@1.2.7`
- `apps/web/node_modules/vite/node_modules/rollup/node_modules/@rollup/rollup-win32-x64-msvc` ← store `@rollup+rollup-win32-x64-msvc@4.62.2`
- 构建链早期还手工补齐了若干 nested `node_modules` 的依赖 junction（`@lezer/common`、`@codemirror/streamparser`、`@marijn/find-cluster-break` 等）与 `@botiverse/oar` patch 态 installation 类型缺口（`packages/bundle/oar-patch/contracts/installation.d.ts`）。

## dist 产物清单

见 `dist-manifest.txt`（20 个文件）。要点：

- `index.html`（854B）引用 `./assets/index-C_bn-9UN.js`（459KB，oxc 压缩）+ `./assets/index-kOaPdgKf.css`（4.1KB）
- `preview.html` + `preview/bootstrap-*.js` + `preview/worker-*.js`（306KB，worker 预览面）
- 品牌字体 Montserrat woff2 ×3 + OFL 许可文本
- sourcemap 随产物（`*.js.map`）

## 验证

- [x] `dist/index.html` 存在
- [x] 引用资源齐全：6/6 引用解析成功，0 缺失；preview.html 2/2
- [x] client 插件 bundle（各包 `lib/client.js`）由 client tsdown face 全部产出（供 dsh-web-app 运行时经 client module system 加载，不进 dist）

## dist 进引擎增量包方案

见 [`engine/dist-payload-plan.md`](../../engine/dist-payload-plan.md)（**定稿 v1.0，2026-12-22，R2 已 resolved**，commit `6e31398`：整树原子切换、不做 dist 单独热更、发布工作流内独立 CI job `build-dsh-web-dist` 构建并注入引擎包）。
