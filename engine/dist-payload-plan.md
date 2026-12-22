# dist 进引擎增量包 · 方案初稿（T302 前定稿）

状态：初稿（S-1a 产出，2026-12-22）。定稿前 T302 评审。

## 1. 现状与约束

- dsh npm tarball 不含前端 dist（侦察确认）；`dsh-web-app` 从 workspace 包 `@deepseek-ai/dsh-web-frontend/dist/index.html` 取 dist，缺 dist 启动即停、无源码回退。
- dist 只能从 dsh 源码 checkout 构建（构建链：tsc host → tsdown host → tsdown client → vite build，实测命令与耗时见 `spike/evidence/S-1a/build.md`）。
- 引擎增量包（PRD §4.1）：`files/engine/<sha16>/`，`.installed` 最后写；profile 与 plugin-sources 不受升级影响。**web 前端 dist 属于引擎产物面，随引擎升级一起走。**

## 2. dist 的来源与版本锚定

- dist 与引擎（dsh 版本）**同源同版**：引擎升级到 dsh `X.Y.Z` ⟺ dist 由该 tag 的源码构建。dist 内容 hash 进引擎目录名的一部分（`<sha16>` 取引擎产物指纹，含 dist 指纹，见 §4）。
- 构建环境固定：Node ≥24.22.3 + pnpm，离线 store 预热。CI 构建 job `build-dsh-web-dist`（checkout `apps/cli` tag → 构建链 → 产物上传 artifact `web-dist-<dsh-version>-<dist-sha8>`）。

## 3. 引擎包内布局（PRD §4.1 目录扩展）

```
files/engine/<sha16>/
  libnode/<abi>/…            # T001 产物
  web/                       # 前端 dist 原样平铺（index.html 在根）
    index.html  preview.html  manifest.webmanifest  *.svg  *.png
    assets/  preview/
  profile/  plugin-sources/  # 既有布局不变
```

- `dsh-web-app` 的 dist 根改为安装目录内 `web/`（安装时由壳/引擎启动器注入 `DSH_WEB_FRONTEND_DIST` 环境变量或启动参数，源码侧零改动——workspace 包 exports 仍指向源码 checkout 构建产物，引擎发行态从安装目录取）。
- dist 不压缩存储（zip 已在增量包层）；sourcemap 不进包（构建期剥离，`*.map` 不拷贝，节省 ~2.8MB）。

## 4. 升级与增量

- 增量判定：引擎产物指纹 = `sha256(libnode 产物清单 + dist 文件清单)` 前 16 位。dist 变了 → 引擎目录名变 → 走既有 9 步升级流程（PRD §4.2），`<previous>` 保留 1 份。
- dist 单独热更：**不做**。dist 与引擎二进制同生命周期，避免双版本漂移（UI bundle 与 host lib ABI 不匹配时症状隐蔽）。
- 失败回退：`<previous>/web/` 随目录保留，回退即切指针。

## 5. 风险登记

- **R2（本次登记）**：每次引擎升级都要重建 dist → 构建链进 CI，dist 产物按版本归档（artifact 保留策略：最近 4 版）。离线构建依赖预热 store；Node 大版本升级时构建链需复测（vite/rolldown/tsc 三处）。
- R3（衍生）：dist hash 进目录名 → 目录名长度稳定 16 位，构建脚本需保证指纹稳定（同源码同环境 → 同 dist）。

## 6. 待 T302 定稿项

1. `dsh-web-app` dist 根注入方式（环境变量 vs 启动参数 vs 打包时 patching）——需引擎侧确认 workspace 包 exports 在发行态的解析路径。
2. dist 是否随 `engine-staging` 原子移动（倾向：是，整目录原子移动）。
3. CI job 归属（引擎构建 job 内 vs 独立 job）。
