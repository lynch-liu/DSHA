# T101-PREP · dsh-mobile profile 草案 + 主机侧装载验证（静态/主机实测，非安卓实测）

> **口径声明**：本目录包含两类内容，必须区分——
> ① **静态推导**（继承自 [`../S-3-prep/README.md`](../S-3-prep/README.md)，逐条 `文件:行` 证据），产物是补丁层文件本身；
> ② **主机侧实测**（Windows + Node v24.22.3 跑 `dsh --dump-config`，见 §4），只证明 profile 的**组合语义与终态行值**正确，**不证明**任何插件在安卓 bionic 运行时能装载/工作。
> S-3 / T101 的真机验收步骤（引擎起进程、WebUI 可达、被禁插件语义化报错）**全部未开始**，清单见 §6。禁止把本文件当作 S-3「通过标准」已勾选的依据。
>
> 基线：`dsh-src` @ 0.3.0-rc.4。所有上游行号随版本漂移，T101 收口时按当时树重新对点。

## 1. 本卡做了什么（对应 t7 五分项）

| 分项 | 状态 | 位置 |
|---|---|---|
| (a) bundle 目录 | ✅ | [`files/bundles/dsh-mobile/`](../../../files/bundles/dsh-mobile/)（`package.json` + `cordis.patch.yml`，142 行、35 个目标行） |
| (b) profile 目录 | ✅ | [`files/dsh-home/profiles/dsh-mobile/`](../../../files/dsh-home/profiles/dsh-mobile/)（`package.json` / `cordis.yml` / `cordis.patch.yml` 空占位 / `pnpm-workspace.yaml`） |
| (c) 主机侧 `--dump-config` 装载验证 | ✅ | 本目录 `dump-config.out` / `dump-config.err` / `verify-dump.out` / `verify-dump.mjs` / `run-dump.ps1`（可重放），结果 §4 |
| (d) profile bundle 清单进 engine-manifest 字段约定 | 提案 | §5（t4 `build-engine.sh` 已 failed 无产出，约定由本卡定义、T102 采纳） |
| (e) README | 本文件 | — |

与 S-3-prep 推导稿的关系：`files/bundles/dsh-mobile/cordis.patch.yml` 是
[`../S-3-prep/mobile-overlay.cordis.patch.yml`](../S-3-prep/mobile-overlay.cordis.patch.yml)
的**正式落位版**（推导稿已加指针注、不再更新）。两处差异：① 从"profile 用户层 cordis.patch.yml 片段"改为 **bundle 自带补丁层**（对齐 PRD AD-2：bundle-mobile 是第三个 bundle，不是用户手改层）；② cua 段从"注释掉、赌上游门"改为 **8 行显式钉死**（理由见 §3.3）。

## 2. profile 装载机制（为什么是这个形状）

引用均为 `dsh-src/` 相对路径：

- **profile 解析**：`--profile dsh-mobile` → `resolveProfileDir`（`packages/boot/app-boot/src/profile.ts:180`，路径 `$DSH_HOME/profiles/<name>`）→ `loadProfile`（:819）→ `loadProfileDirectory`（:768，读 manifest 的 `dsh.profile.bundles` 数组并逐 bundle `resolveBundleDir` :741：先安装锚点 `<install>/node_modules/<pkg>`，再 `<profile>/node_modules/<pkg>`）。
- **层序 = 补丁叠加**：`composeEntries`（:848）把各 bundle 的 `dsh.bundle.patch` 依 manifest 顺序以**同一算法**合成，profile 目录自身的 `cordis.patch.yml` 与 `--patch` 覆盖层再往后叠（`apps/cli/src/profile-boot.ts:193-199` 的 `prepareProfile` 会重写 profile 根 `cordis.yml` 为空入口，注释即说明"树按补丁组合"）。行以 `id` 寻址、后写覆盖；补丁替换目标行的**整个 `config`**、不做键级合并（`packages/bundle/base/cordis.patch.yml:1-13` 头注）→ 所以只有 `disabled: true` 是行级安全操作；改单个配置键（`web-runtime.openBrowser`）必须整段重述。
- **行模型**：`PatchOptions`（`vendor/include/src/patch.ts:5-16`）字段只有 `id/insert/name/config/group/disabled/inject/intercept/isolate`——**没有结构化 platforms 门**。上游的平台条件全是 `disabled: !!js process.platform …` 表达式（如 `base:271,277`）。因此本层用**布尔 `true` 静态钉死**，不依赖安卓运行时 `!!js` 求值。
- **`dsh.bundle.platforms` 刻意不声明**：缺省 = 全平台可装载（`packages/boot/app-boot/src/bundle-platform.ts:27-35`，NODE_PLATFORMS 含 `android`）。若声明 `["android"]`，主机上跑 `--dump-config` 会整层 skip，§4 就无法验证——真机上再按 T102 打包侧口径决定是否补声明（§6-7）。
- profile 三件套模板照抄 `initProfile`（`profile.ts:213-232` + `PROFILE_PATCH_TEMPLATE:189-193` + `PROFILE_PNPM_WORKSPACE:199-204`），保证与 `dsh profile init` 生成的结构一致，安卓壳首启若走 `initProfile` 也不会产生形状差异。

## 3. 禁用清单（35 行）内容与理由

逐条机制证据（`文件:行` + "为什么安卓 WebView 下不可用/有害"）在
[`../S-3-prep/README.md`](../S-3-prep/README.md) §2，此处只记落位后的分组与本卡增量。

### 3.1 plan.html T101 点名行（§2.1–2.7）
`web-runtime`（保留行、config 整段重述为 `openBrowser: false`）、`open-in-app` / `ui-open-in-app` / `ui-file-actions`、`shared-texture`、`terminal-controller` / `ui-sidebar-terminal`、`schedule` / `ui-schedule`、遥测出端 5 行（`otel` / `session-telemetry-otel` / `desktop-product-telemetry` / `product-analytics` / `session-log-deepseek` / `plugin-package-inventory-deepseek`）。

### 3.2 清单外扫描新增（S-3-prep §2.8）
office 渲染链（`office-kit` / `skill-office` / `ui-sidebar-documentpreview`，poppler/Desktop python 外部进程依赖）、MCP（`mcp-manager` / `mcp-account` / `mcp-resources`，stdio=spawn 子进程）、开发者面向（`harness-dev-context` / `client-hmr` / `ui-directory-picker-native`）、沙箱执行器（`bash-sandbox` / `pwsh-sandbox` / `tool-bash`——base 门只排 win32，安卓下 `bash-sandbox`/preset `tool-bash` **默认是启用的**，属清单外主要杀伤面）。

**与补丁池去重**（不重复禁用/不改）：06-ripgrep-from-path、09-sharp-wasm-android、12-spill-sweep、01-flock、13-attachment 已覆盖项；保留行 `subprocess`/`ptc-runtime`/`sandbox`/`sandbox-policy`/`fs-sandbox`（PTC 与 fs 工具依赖 + 安全层），理由注在补丁文件 :139-142。

### 3.3 本卡增量：cua 8 行全部显式钉死
推导稿原方案是"依赖上游门、只留注释"。落位时确认官方 web-app bundle 的 `dsh.bundle.patch` 清单**包含 `./cua.patch.yml`**（`packages/bundle/web-app/package.json`），8 行必然进栈、无法"不列即剥离"；其中 5 行无门或门在安卓求值为启用（`dsh-src/packages/bundle/web-app/cua.patch.yml:5,9,24,27,30`）。故 8 行全部 `disabled: true`，其中 3 行（`ui-cua`/`cua-macos`/`cua-windows`）上游门在安卓本已禁用，钉死仅作兜底（注释已区分）。

## 4. 主机侧实测（本卡唯一"实测"，范围=行组合终态）

- **命令**（可重放：[`run-dump.ps1`](run-dump.ps1)）：
  `DSH_HOME=<本目录>/test-home` 下用绝对路径 node（v24.22.3，`C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe`）跑 `dsh-src/apps/cli/lib/bin.js --profile dsh-mobile --dump-config`。
- **test-home 是副本**：`test-home/profiles/dsh-mobile/` 复制自 `files/dsh-home/...`，其 `node_modules/@deepseek-ai/dsh-mobile` 是指向 `files/bundles/dsh-mobile/` 的 junction。原因：`loadProfileDirectory` 的 `migrateCuaBundle` 可能**改写** profile manifest（`profile.ts:768-804`），不得污染仓库原件；test-home 不入库（`.gitignore`），由脚本重建。
- **结果**：exit 0；stderr 0 行；stdout 1444 行 / 51728 字节（`dump-config.out`）。三层 bundle 全部装载（无平台 skip）。断言脚本 `verify-dump.mjs` 解析 dump（`renderConfigDump` 见 `packages/boot/app-boot/src/index.ts:650`；注意组行的 `disabled` 会被渲染在其嵌套 `config` 列表**之后**，解析器已处理）：**RESULT: ALL PASS / 35 targets**（`verify-dump.out`）——34 行终态 `disabled: true` + `web-runtime` 重述段 `openBrowser: false`。
- **owner 头计数**：顶层行 `# == …, patched by @deepseek-ai/dsh-mobile` 共 18 个；cua 嵌套 6 行随 `cua-runtime`/`ui-cua` 组头计入。两处"同值钉死"不改变现值故 owner 头不带 dsh-mobile（`tool-bash` 终态由 web-app 层 `wa:607-608` 已置 true、`pwsh-sandbox` 非 win32 门已 true）——我们的行是对上游回改的兜底，终态正确性以 dump 为准。
- **⚠ 实测边界**：`--dump-config` 是离线组合 + dump，**不求值 `!!js` 表达式**（`apps/cli/src/dump-config.ts` 头注）、不装载插件、不启服务。禁用行在运行时被跳过的行为、以及被禁插件的调用方回退语义，全部属于 §6 真机复核。

### 4.2 KNOWN GAP（本卡新发现，t6 §5 存疑项定案）
`preset-standard` / `preset-ptc` / `preset-cordis` 行的 `config.plugins` 是**插件配置数据**而非补丁树组行——顶层 `- id: tool-schedule` 类补丁**不可达**它（dump 实测：内嵌 `tool-bash` 仍带 `!!js process.platform === 'win32'` 门=安卓求值启用；`tool-schedule`/`tool-document` 无 `disabled` 键=启用）。后果：preset 挂载这些工具，而其 host 侧依赖（`bash-sandbox`、顶层 `schedule` 行、office 链）已禁 → 模型工具面出现必败工具。处置选项（T101 真机卡决策）：
- **A（推荐）**：本层整段重述三个 preset 行的 `config`（照抄 `dsh-src/packages/bundle/web-app/presets/{standard,ptc,cordis}.patch.yml` 并把这三类 tools 条目摘除）——语义精确，代价是复制 ~3×40 行 config，上游 preset 变更需同步；
- **B**：`agent-preset-registry` 改挂 `minimal` preset——一行改动，但砍掉 web-app 工具面整体形态，需产品确认；
- **C**：接受 tools 挂载后运行时报错——违反 S-3"语义化错误而非白屏"口径的精神，仅作过渡。
### 4.0 KNOWN GAP 问题复现（t11 收口）

- **现象**：`--dump-config` 渲染的 preset-* 行 `config.plugins` 内嵌条目保留上游原样——`dump-config.out:839-841` 内嵌 `tool-bash` 仍带 `!!js process.platform === 'win32'` 门（安卓求值=**启用**）、:853-854 `tool-schedule`、:976-977 `tool-document` 无 `disabled` 键。即 §3 补的顶层 `tool-bash` 行**管不到**它们。
- **最小复现**：`./run-dump.ps1` 后看 `dump-config.out:839`（或旧 `verify-dump.out` KNOWN GAP 打印行）。
- **根因**：补丁按 id 寻址注册表 entries，只收顶层行；preset 行是顶层行，其 `config.plugins` 内嵌条目只是插件配置数据，整段随父行 config 覆盖、不单独注册（`vendor/include/src/patch.ts:111-121` mount() 只注册带 id 的行；`:154-155` 非 insert 补丁要求目标在 entries 中，否则 warn `entry not found`；`:167-170` 逐键赋值，config 在 overrides 中即整体覆盖、无键级合并）。

### 4.1 KNOWN GAP 处置（t11 已选定方案 A 并落地）

- **A（选定）**：本层整段重述 preset 行的 `config`（照抄 `dsh-src/packages/bundle/web-app/presets/{standard,ptc,cordis,minimal}.patch.yml` 并摘除安卓必败条目）——语义精确，代价是复制 config，上游 preset 变更需同步。
- **摘除集**（安卓必败且宿主依赖已禁）：`tool-bash`（依赖已禁 `bash-sandbox` + node-pty 无 bionic 移植）、`tool-schedule`（依赖已禁 `schedule` 行）、`tool-document`（依赖已禁 `office-kit`）；minimal preset 的 `terminal-bash`/`persistent-bash` 同 terminal 依赖。**保留** `tool-pwsh`/`persistent-pwsh`（上游 `!!js process.platform !== 'win32'` 门在安卓已禁）与其余全部条目逐字保留；chat preset（`dsh-src/packages/bundle/web-app/presets/chat.patch.yml:10-41`）无 bash/schedule/document 条目，不受影响。
- **未选 B/C 的理由**：B 改挂 minimal 砍掉 web-app 工具面整体形态，需产品确认；C 接受运行时报错违反 S-3"语义化错误而非白屏"精神。A 是唯一既闭合 GAP 又不改产品形态的方案。
- **验证**（t11 实测，主机侧静态组合）：`run-dump.ps1 -Tag gapfix` → `dump-config.gapfix.out` 49,821 B、stderr 0；`verify-dump.gapfix.out` `RESULT: ALL PASS / 35 targets + 23 gap assertions`（原 35 项零退化 + 23 项新增 gap 断言全过：14 项摘除确认 + 9 项保留确认）。证据归档于本目录。

## 5. (d) engine-manifest 的 profile 字段约定（提案，供 T102 `build-engine.sh` / T501 采纳）

现状：t4 卡 failed 无产出；`engine/dist-payload-plan.md:50` 只锚定"字段名由 T102/T501 定"且清单必带 `dist.version/dist.sha256/dist.sha8`。本卡定义（建议追加到引擎 `<sha16>/engine-manifest.json` 根级）：

```json
"profile": {
  "name": "dsh-mobile",
  "bundles": ["@deepseek-ai/dsh-base", "@deepseek-ai/dsh-web-app", "@deepseek-ai/dsh-mobile"],
  "bundleVersions": { "@deepseek-ai/dsh-base": "0.3.0-rc.4", "@deepseek-ai/dsh-web-app": "0.3.0-rc.4", "@deepseek-ai/dsh-mobile": "0.3.0-rc.4-prep.1" },
  "mobileLayer": { "sha256": "<files/bundles/dsh-mobile/cordis.patch.yml 的 sha256>" }
}
```

- `bundles` **顺序即补丁层序**，与 `files/dsh-home/profiles/dsh-mobile/package.json` 的 `dsh.profile.bundles` 一致；壳首启复制 profile 后按此清单核对引擎 npm 树内是否齐备。
- `mobileLayer.sha256`：自写禁用层的校验值——它不在引擎 `<sha16>/node_modules` 发布树里（以 APK assets 随壳走，见 §5.1），升级演练时 Kotlin 侧比对它来决定 profile 目录是否可复用（PRD:485 bridgeCompat 同款机制）。
- `bundleVersions` 重叠 `dist.version` 的信息是可接受的：bundles 是**清单**不是版本源；版本比对以 dist 三元组为主。
- **本卡不产出任何生成器/校验代码**；落地属 T102。

### 5.1 安卓侧分发口径（供 T102/T103，本卡已在头注声明但此处汇总）
- `files/dsh-home/` → 复制到 `$DSH_HOME`（`DSH_HOME` env 或默认 `<app私有家>/dsh`；`packages/util/home-paths/src/index.ts:18,135-136`）。profile 目录**直接复制**即可，无安装步骤（`resolveBundleDir` 的 profileDir 锚点会找到 `node_modules/@deepseek-ai/dsh-mobile/`）。
- `files/bundles/dsh-mobile/` → 复制到 `<profile>/node_modules/@deepseek-ai/dsh-mobile/`（普通目录复制，**不要 symlink/junction**——安卓 app 私有目录不需要特权限，而符号链接在部分 SELinux 策略下 readdir 行为不同）。主机验证用 junction 只是等价于"目录存在且含 package.json"的最省事形态。
- base/web-app 两 bundle 随引擎 npm 扁平树走（`<sha16>/node_modules/@deepseek-ai/…`，见 dist-payload-plan §1），profile 目录里**不要**再放它们的副本，否则 profileDir 锚点抢先命中旧版。

## 6. 需真机/模拟器复核的项（S-3 / T101 本体清单）

1. 引擎在 bionic+libnode(android) 上 `dsh --profile dsh-mobile --host 127.0.0.1 --port 0` 端到端起进程、WebUI 在 WebView 可达（本卡仅证明行组合）。
2. ~~§4.1 GAP 的 A/B 方案落地~~ **t11 已选 A 落地**（§4.0/§4.1）；真机只需复核：模型工具面确认 `tool-bash`/`tool-schedule`/`tool-document`/minimal `terminal-bash`/`persistent-bash` 不再出现（或出现且报错语义可接受）。
3. `session-log-deepseek` 禁用后 `llm-deepseek` 请求链是否报错（若是 API 契约件→回退保留并单列，S-3-prep §5 遗留）。
4. `mcp-manager` 等禁用后 web 设置页对应 tab 的降级行为（读取方是否有空态而非白屏）。
5. `ui-file-actions` 禁用后 download 动作语义是否受损（S-3-prep 建议整行去留实测后定）。
6. 保留的 host `directory-picker` auto 变体在安卓的探测路径（`canExecute` 在 bionic 上是否会抛而非返回 false）。
7. `dsh.bundle.platforms` 是否补声明 `["android"]`（本卡为可验证性刻意留空；留空在安卓无副作用——纯 yml 层无平台专属 import）。
8. `migrateCuaBundle`/`normalizeShippedProfile` 改写 app 私有目录 profile 的行为确认可接受（本卡用副本绕开，真机首启绕不开）。
9. `sandbox`/`fs-sandbox` 保留行在安卓 runner 缺失下的 fail-closed 行为（工具直接报错 vs 静默无沙箱——后者不可接受）。

## 7. 与 T101 出口条件的边界

T101 出口 = 真机上 dsh-mobile profile 正常启动 + 台账 `needs-work` 行回填。**本卡只是草案 + 主机侧组合验证**，不构成 T101/S-3 任何一项的完成或勾选。
