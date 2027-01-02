# js/patches · 补丁池（DSH-Android → dsh 0.3.0-rc.4）

本目录是 **DSHA 的移植产物**（项目名统一见 D-8；各 `.patch` 的 `From:` 行是历史记录不改写），由 `tools/dsh-upgrade-ledger.mjs` 按序号对引擎依赖的 vendored 构建产物串行应用。上游来源为 [jackwener/DSH-Android](https://github.com/jackwener/DSH-Android)（Apache-2.0）；版权与归属见仓库根 `NOTICE`。这里不重写上游仓，也不把本项目生成的 hunk 标成上游提交。

**PATCH-1 交付状态（2026-12-22）：** 23 个文件入仓；在 `0.3.0-rc.4` 候选上真实执行台账，**退出码 0，PASS：16 applies / 0 drift / 0 broken / 0 known-broken / 7 retired（均为 `keep:false`，不参与应用）**。原始报告见 [`js/ledger/reports/2026-12-22-post-patch1-engine-upgrade-report.json`](../ledger/reports/2026-12-22-post-patch1-engine-upgrade-report.json) 及同名 `.md`；核对记录与产物哈希见 [`PATCH-1 verification`](../ledger/reports/2026-12-22-post-patch1-verification.md)。

## 上游快照与格式约定

- 2026-12-22 通过 GitHub 网络获取上游默认分支快照，实际 checkout 的 HEAD 为 **`f826020a4c927929e5b93594d925d886f879c418`**（`Merge #119 (native tool-result cards)`，2026-12-21）。该快照的 `js/patches/` 有 23 个 `.patch` 文件，与台账配置的 23 个条目一一对应。
- 上游 tag `v0.3.11` 指向 `69ebd40d1d1d1d9760eaf7e1ee8b94a1e1ac95a7`（2026-11-05）。任务简述称「v0.3.11 的 25 个补丁」，但实查该 tag 的 `js/patches/` 没有 23/24/25、另有 `08-sdk-approval-user-questions.patch`，并非 25 条；抓取到的默认分支 HEAD 才包含配置列出的 23/24/25。因此以**实际抓取到的 `f826020…` 源码**为准并如实记录，不把 HEAD 快照写成 v0.3.11。
- **16 个启用项**从上游同名补丁的意图/原始 hunk 出发，对照 `0.3.0-rc.4` 的 vendored 构建产物重锚，再用 `git format-patch` 生成邮件补丁。16 个提交的说明与尾注统一引用真实快照 `Upstream-Commit: f826020a…`、`Upstream-Path: js/patches/<同名补丁>`、`Port-Note`。其中 13、19 是语义重写（见下）；其余启用项重新生成/校正上下文与行尾，目标产物是 rc4 的 `lib/*.js`，不伪称上游原样可用。
- **7 个停用项保留上游原始补丁字节**作为来源记录（04/05 由台账配置显式标 `disposition: "disposed"`；其余 5 个是 AD-3 / 本项目自有实现替代的退役项），由 `keep:false` 保证不应用。其中 04/05 是「0.3 已无旧挂点」的不兼容处置，不是移植完成。

## 清单（与 `js/ledger/dsh-ledger.config.json` 对齐）

| 文件 | 台账判定 | 来源形态 | 说明 |
|---|---|---|---|
| `01-flock-android.patch` | applies | rc4 重锚 | flock addon 以 `libdsh_flock.so` 从 `nativeLibraryDir` dlopen；目标包版本线独立，改 pin 须复核 |
| `02-require-builtin-expose-internals.patch` | applies | rc4 重锚 | `require` 内置模块，配合 `--expose-internals` |
| `04-shell-system-bin-sh.patch` | retired · **disposed** | 上游原文保留 | rc4 删除旧 `dsh-bash-local` execute 挂点；改由 profile 的 `shellPath`/`dialect` 配置承担，不把旧 hunk 当已移植代码 |
| `05-hardlink-copy-fallback.patch` | retired · **disposed** | 上游原文保留 | rc4 fs 写入改为暂存 + 原子替换，无原 `link()`/EXDEV 挂点；附件去重 link 不是同一路径 |
| `06-ripgrep-from-path.patch` | applies | rc4 重锚 | `rg` 以 `librg.so` + `files/bin` 符号链接提供 |
| `07-android-profile-template.patch` | retired | 上游原文保留 | 本项目首次启动自写 `files/dsh-home/profiles/dsh-mobile`，不再向 `dsh-official-bundles` 塞模板 |
| `09-sharp-wasm-android.patch` | applies | rc4 重锚 | sharp 走 wasm 构建，避免原生 addon |
| `10-sdk-extension-methods.patch` | retired | 上游原文保留 | SDK stdio 通道相关；AD-3 之下壳不再是 SDK 客户端 |
| `11-sdk-prompt-time-zone.patch` | retired | 上游原文保留 | 时区注入改由 plugin-guard 的 prompt section 承担（对齐 0.3 time-context） |
| `12-spill-sweep-android.patch` | applies | rc4 重锚 | spill 清扫适配应用私有目录；重锚后 0 漂移 |
| `13-attachment-dir-sync-android.patch` | applies | rc4 **语义重锚** | 附件目录 fsync 只碰本 uid 拥有的目录；见下 |
| `14-llm-lite-transport-cause.patch` | applies | rc4 重锚 | 第三方模型适配器传输失败保留并展示底层根因与目标地址（直连回退见 24） |
| `15-http-proxy-exclusion-globs.patch` | applies | rc4 重锚 | `NO_PROXY` 通配语义；回环恒直连 |
| `16-llm-lite-usage-null-parse-errors.patch` | applies | rc4 重锚 | `usage:null` 帧与畸形 JSON 容错 |
| `17-llm-lite-reasoning-echo-gateway-compat.patch` | applies | rc4 重锚 | 推理内容回显的网关兼容 |
| `18-llm-lite-route-headers-model-access.patch` | applies | rc4 重锚 | 路由头与模型访问 |
| `19-tool-command-owners.patch` | applies | rc4 **语义重写** | 插件/命令归属在作用域注册表上重写；见下 |
| `20-plugin-market-fetch-hook.patch` | applies | rc4 重锚 | 市场抓取镜像兜底 |
| `21-sdk-prompt-steer.patch` | retired | 上游原文保留 | SDK 插话；Web 前端自己管运行中插话 |
| `22-llm-lite-declared-reasoning.patch` | applies | rc4 重锚 | 自定义模型声明推理档位 |
| `23-llm-lite-responses-encrypted-reasoning.patch` | applies | rc4 重锚 | openai-responses 加密推理项原样回传 |
| `24-proxy-direct-fallback.patch` | applies | rc4 重锚 | 代理失败回退直连 |
| `25-sdk-query-plugin-commands.patch` | retired | 上游原文保留 | SDK session/query；不走 SDK 通道 |

配置编号没有 03、08；不存在的条目没有补造文件。`24` 重锚同时改 `@snnh/dsh-llm-service-lite` 与 `@deepseek-ai/dsh-http-proxy`，其余启用项目标见各补丁头。上游 04/05 的原文及 5 个项目退役原文均直接取自上列 `f826020…` 快照的 git blob（LF、未受 checkout 的 autocrlf 改写；blob 见验证记录），未混入重写 hunk。

### 两条 disposed（不兼容旧挂点）

- **04 shell `/system/bin/sh`**：rc4 是 `dsh-terminal-bash`，shell 解析已配置化（`DEFAULT_BASH_SHELL`、`shellPath`/`shellDialect`），旧 `dsh-bash-local` 的 `execute(spec)` 改写位置不存在。该能力若需要，应在目标 Android profile 通过配置选择并实测方言（`/system/bin/sh` 不是 bash）；本目录不声称它已经过真机验证。原文仅作溯源，`keep:false`。
- **05 hardlink → copy fallback**：rc4 的 `dsh-util-file-operations` 暂存写 + 原子替换替代了旧发布路径，旧 `link()`/EXDEV hunk 无挂点。上游原文横跨 fs/attachment/session 三包，硬套会把无关的去重 link 与旧写入策略混在一起；故不启用，`keep:false`、`disposition:"disposed"`。如未来某个附件共享存储场景需要复制回退，应另立卡片在 rc4 的真实写路径设计，而非复活此补丁。

### 13 · 附件 fsync 迁到 rc4 的 store 实现

上游只针对 Android 不可 open/不支持目录 fsync 的失败模式；rc4 将 store 逻辑构建在 `@deepseek-ai/dsh-attachment-local/lib/index.js`，原判定中设想的 `store.ts`/`stat import` 位置已变。重锚保留 rc4 的 `link`/`rename` 导入，新增 `stat`，并在同一构建产物内：

- `syncDirectory`：目录 `open` 得 `EACCES`/`EPERM` 时跳过（不是本 uid 可同步的目录）；`handle.sync()` 得 `EINVAL`/`EROFS`/`ENOTSUP`/`EOPNOTSUPP` 视为文件系统不支持目录 fsync，其余错误仍上抛。
- `ownedAncestor(home)`：从 `home` 向父目录用 `stat().uid` 与 `process.getuid()` 对比，找到本进程拥有的最高祖先；无 `getuid` 的平台退回到文件系统根。
- `ensureDurableHome`：先 `mkdir(home,{recursive:true,mode:448})`，再 `ensureDurableDirectory(home, await ownedAncestor(home))`；不再无条件向只读/系统拥有的祖先 fsync。

这是 rc4 存储布局上的等价目标移植；不保留旧行号假上下文。未在 Android 真机跑 mount/FUSE/erofs 矩阵。

### 19 · 工具与命令归属按 rc4 注册表重写

上游是 flat registry 时代的 `ownerOf` 调整，不能平移到 rc4。重写在 `@deepseek-ai/dsh-commands/lib/index.js` 与 `@deepseek-ai/dsh-tools/lib/index.js`：

- 命令归属按经 `view(agent)` **有效注册解析后的规范化注册**记键；不再用扁平命令表猜测归属。
- 工具归属记在真正裁决的 `ToolLayer` 上，随 `registered()` 的遮蔽、restrictions、guidance 注册、释放和 include 传递；include 保留 owner 身份，不把所有权吞成子层自己的。
- `ownerOf(name, scope?)` 返回 Loader entry 身份的副本，不暴露注册表内部可变对象；rc4 的 `ToolBatchInput.agent` 路径一起纳入。

## 台账校验与复现

在 `repo/` 下：

```bash
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --offline --write-report
```

2026-12-22 实跑退出码 **0**，摘要：

```text
PASS  candidate=0.3.0-rc.4 applies=16 drift=0 broken=[] known=[] retired=7 指南缺判定=0
```

工具默认写 `out/engine-upgrade-report.{json,md}`；归档副本在 `js/ledger/reports/2026-12-22-post-patch1-engine-upgrade-report.{json,md}`（报告由工具原样写出，`.md` 保留其 ANSI 着色）。`--offline --write-report` 也能重放，说明补丁门实际校验了这 16 个补丁和 vendored 源，不再因为目录为空而 vacuous。

**Windows 行尾说明（工具修复）**：Git for Windows 自带的 GNU patch 默认以文本模式读补丁；`@snnh/dsh-llm-service-lite/lib/index.js` 等 vendored 产物是 CRLF，标准 `git format-patch` 的 hunk 也带 CR，未加 `--binary` 时会被误报 `different line endings`。`tools/dsh-upgrade-ledger.mjs` 的 dry-run 与真实 apply 均已加 `--binary`，保留补丁字节（Linux GNU patch 同样支持）。另在 Windows 上须让 `tar` 解析到 `C:\Windows\System32\tar.exe`（bsdtar）而非 Git 的 GNU tar，否则 `C:\…` 会被误当远程主机名；本机把 Git `usr/bin`（提供 `patch`）放在 PATH 的 System32 之后即可。

**核对强度与边界**：

- 台账不是只比文件名：逐个 `patch --dry-run` 后真实串行应用，16 个全部 `applies`、0 failed hunk、0 offset/fuzz、0 missing package、staging 无错误。
- 应用后的 staging 中，11 个被修改的构建产物逐文件 `git hash-object --no-filters` 对照移植提交的 blob 全等，且 11 个 `node --check` 通过；即 16 个生成的补丁不仅能过上下文匹配，还精确重建重锚后的产物（含 CRLF 字节）。
- 边界：这里验证的是 rc4 vendored 构建产物的应用/产物一致性；未构建 Android libnode/APK，未在真机执行 fsync、云端代理或插件归属的端到端行为矩阵，也未改 `expectedFailures`/`guides-seen.json` 来放水。

## 0.4.0-rc.1 新增 · 26-android-session-link-publish.patch（2026-12-30，T83）

以上 rc4 清单为历史记录；rc.1 的启用集以 js/ledger/dsh-ledger.config.json 为准。26 是 DSHA 自有补丁（非上游 hunk）：

- **问题**：Android 应用私有目录的 SELinux 策略拒绝 link(2)（EACCES）。rc.1 会话持久化在 jsonl 的 publishCurrentExclusive / materializePosix 与 sqlite 的归档/路由标记发布仍用硬链接做独占发布，任一轮请求在写入首条会话日志时就以 EACCES: permission denied, link ... -> ...session.v4.jsonl.zstd 失败；后续的 illion-context 因没有任何成功请求而显示“看不到上下文”。这是 0.3 时代同类修复未进入 rc.1 补丁集导致的回归。
- **改法**：三个文件（dsh-session-persistence-jsonl/lib/index.js、.../lib/worker.cjs、dsh-session-persistence-sqlite/lib/index.js）各自内嵌 linkOrAndroidPublish。先照旧 link()，仅当错误码是 EACCES/EPERM/ENOSYS/ENOTSUP/EOPNOTSUPP 时回退：open(target, "wx", 0o600) 以 O_EXCL 占位（目标已存在仍得 EEXIST，不覆盖已有会话），关闭句柄后 
ename(source, target) 用已写完的临时文件原子替换占位；rename 失败清理占位后原样抛出。其他 errno、Windows/POSIX 正常路径与返回语义全部保持。
- **验证**：补丁以 patch.exe -p1 --forward 在 0.4.0-rc.1 原样产物上应用成功（3 文件全匹配）；3 个文件 
ode --check 通过；离线语义测试 15/15（EACCES 回退发布、已存在目标 EEXIST 不覆盖、非白名单 errno 原样抛出、link 成功路径不变、rename 失败清理占位）。真机见 T83 流水。
