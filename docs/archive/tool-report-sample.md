# dsh 升级台账报告 · 0.3.0-rc.4（基线 0.2.2-rc.5）

生成时间：2026-12-21T09:25:14.169Z　工作目录：`/tmp/F/toolchains/out/ledger-stage`

## 结论

❌ 阻断——不得发布到 stable 引擎通道

| 项 | 数 |
|---|---|
| 补丁：可用 | 13 |
| 补丁：有小漂移（offset/fuzz） | 1 |
| 补丁：**新出现的失败** | 0 |
| 补丁：已登记的待修（known-broken） | 4 |
| 补丁：本项目弃用（retired） | 5 |
| 上游指南：区间内新增 | 83 / 共 283 |
| 指南：无判定 | 60 |
| 指南：判定含糊（not-applicable 未写原因等） | 0 |

## 缺判定的上游指南

- `v0.3.0-rc.2/chat-tools` — 内置聊天预设省略工作目录提示，只提供网页搜索和抓取工具。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.3.0-rc.2/computer-use-skill` — 原生电脑操作提供方默认注册内置的 computer-use 技能，可能会覆盖同名技能。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.3.0-rc.2/cua-native-cleanup` — 自动电脑操作相关包移出实验组后，旧目录里的原生构建产物可能导致 make clean 中止。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.3.0-alpha.1/client-ui-rewind-removed` — 实验性的 `@deepseek-ai/dsh-client-ui-rewind` bundle、`ctx.rewind` 服务与 `rewind` Remote 以及已发送消息下的撤回控件已移除。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/app-cast-frame-rate` — app-cast 的 frameRate 默认值由 30 降为 15，实时窗口预览的刷新频率最多只有原来的一半。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/cua-macos-window-watches` — macOS Computer Use 使用 recentActivityWindowMs 设置一次性窗口监视的时长。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/cua-windows-user-active` — 用户正在使用电脑时，Windows Computer Use 可以跳过桌面动作。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/declarative-agent-config` — `@deepseek-ai/dsh-agent-loop` 不再接受 `config.agents`，也不再发出 `agent-loop/config-start-failed`；请通过 `ctx.agents` 创建和恢复 Agent。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/exec-host-ssh-bootstrap-settings` — SSH 执行主机的顶层 ripgrep 下载设置移入 `bootstrap`。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/exec-host-ssh-node-runtime` — 除非指定目标机器上已有的 Node 可执行文件，否则 SSH 执行主机会准备受管理的 Node 可执行文件。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/forge-tool-missing-failure` — ForgeFailure.code 和 ForgeReadiness.state 新增 tool-missing，forge-github 和 forge-gitlab 在找不到 gh 或 glab 时返回它，对这两个联合类型做穷尽 switch 的代码因此无法通过编译。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/forge-viewer-list-queries` — ForgeViewerQuery 新增必填的 state、order 和 author，ChangeRequestSummary 新增必填的 state 和 createdAt，Forge 提供方的登录用户列表以及 listForViewer 的每个调用方都要修改。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/pi-ai-1-9-model-catalog` — pi-ai 1.9.0 目录移除了 22 个聊天模型 ID，其中包括两条 Qwen Token Plan 普通路由各 3 个，并降低了部分 OpenRouter 模型的容量。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/projection-cache-cached-snapshot-options` — `ctx.sessionProjectionCache.cachedPredecessorTitle(header)` 已移除；`ctx.sessionProjections.getProjectionsFromCache(header, keys, { acceptLowerFormatVersion: true })` 读取 header 的 Session 格式版本或更低版本写下的记录。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/session-data-service-binding` — `ArraySessionData` 与 `ReadonlyArraySessionData` 的构造函数新增第二个参数——创建它们的 `sessionData` 服务；服务实例随其插件过期，此后 `create`、`open` 与其数据的 `fork` 在触及存储之前拒绝。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/session-panel-activities-api` — `sessionActivities` 服务重命名为 `sessionPanelActivities` 并更新注册方法与条目类型，客户端入口移除了内部面板与分栏组件属性类型的重导出。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/session-projection-publication` — 投影变更通知对每个被驱动事件发布一帧、以其值反映到的日志 watermark 标记，并在客户端可见单元首次被驱动时发布一次。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/session-projection-stopped-units` — 投影单元的 `apply` 抛错时停在它已接受的事件处，不再让读取与驱动失败；`ProjectionSnapshot` 通过新增的 `meta` 与 `error` 字段报告它。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.4/subagent-continuable-provider` — 本地 subagent 提供方以 continuable 声明代替 prepareContinuable()，由 subagent 管理器选定子级继承的父级历史。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/chat-node-presentation-hook` — Chat 节点 renderer 改由节点槽位提供 usePresentation，导出类型 PresentationInjected 被删除。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/cordis-emit-error-isolation` — `ctx.emit()` 现在会运行全部监听器，把它们的同步错误合并为一个 `AggregateError` 抛出，并把被拒绝的监听器 promise 记录到日志而不是任其逃逸。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/cordis-listener-removal-snapshot` — 活跃 dispatch 中在其轮次之前被注销的监听器不再执行；各分发模式都会跳过它，`waterfall` 链继续到下一个监听器。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/cua-application-authorization` — macOS 和 Windows 自动电脑操作辅助程序在原生 getApp 授权记录中省略 persistable 字段。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/cua-macos-other-spaces` — macOS Computer Use 在窗口所在的桌面原位显示其他桌面的窗口，activate 只在实际发出请求时报告已派发，辅助功能未暴露的其他桌面窗口读树返回 WINDOW_ON_OTHER_SPACE。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/cua-macos-window-obscured` — macOS Computer Use 把所选窗口内被遮挡点上的系统指针输入报告为 WINDOW_OBSCURED，不再报告为 FOREGROUND_REQUIRED。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/cua-system-input-default` — Computer Use 现在默认禁止请求使用系统鼠标和键盘。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/desktop-files-remote` — 桌面文件操作迁至 desktopFiles Remote 命名空间并改用新方法名，nativeOpen 配置迁至 workspace-files。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/desktop-three-channels` — 桌面版公开开发版渠道，将每日构建独立为隐藏选项，并限制官网只能发布正式版构建。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/environment-protocol-1` — 执行环境改用线协议 1.0，并把 SSH 守护进程安装在以协议 major 命名的路径，因此整数协议 3 的守护进程会被拒绝，而不是被替换。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/liveshare-plugin-offer-waits-for-bundles` — LiveShare 在插件管理器报告 bundle 列表之前不向分享读者开放任何插件方法，并且从不开放核心 profile bundle 的组件。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/macos-cua-foreground-input` — 用户操作 Mac 时，Computer Use 可能拒绝需要前台的动作。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/message-feedback-live-sessions` — 消息反馈操作现在需要活跃 Session；冷反馈写入、冷读取、feedback/committed 事件与冷遥测上传均已移除。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/models-remote` — 客户端和访问策略必须通过 models Remote namespace 读取模型目录和初始化登录后的默认模型。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/pi-ai-model-catalog` — pi-ai 1.8.0 目录移除了 310 个模型 ID，降低了部分模型容量，并更换了 Qwen Token Plan 的端点。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/pi-ai-request-defaults` — pi-ai 1.8.0 改变了提供商请求的默认系统角色、空工具列表、Anthropic 消息线程和 HTTP 413 的分类。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/ptc-state-loss` — 自定义持久 PTC 提供方需要报告环境失效，模型才能在宿主重置后收到提醒。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/session-empty-seed` — 以显式为空的 seed 创建没有 fork lineage 的 Session 时不再追加 `session/end-seed`；结果与省略 seed 创建的全新 Session 相同。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.3/session-panel-indicator-removed` — `conversation.session.panel.indicator` 插槽已移除，会话面板开关上不再渲染角标。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/apply-patch-default-on` — tool-fs.applyPatch 现在默认取 edit 的值，因此每个保留 edit 且未写 applyPatch 的 tool-fs 行都会提供 apply_patch。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/bundle-row-package-selection` — 安装进 profile 的包不再替换 bundle 以同名插入的插件行所加载的包。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/conversation-focus-kinds` — Conversation View 焦点改为以 kind 区分的值，View Definition 改为列出接受的类型，不再转换 id。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/cordis-inspect-providers-host-runner` — @deepseek-ai/dsh-tool-cordis/host 插件入口被移除，改由 cordis-host-runner 注册 Host 检查提供方。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/cua-macos-show` — macOS CUA 的 show() 区分显示应用和恢复指定窗口。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/cua-windows-partial-observations` — 读取期间有后代元素消失时，Windows getState 返回部分辅助功能树，并标记未读到的位置。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/desktop-channel-convergence` — Desktop 升级会将无版本的 settings.json 迁移至版本 1，在未解锁前隐藏“更新渠道”并将无版本 nightly 偏好重置为 stable，同时将打包与发布工作流改为默认 stable 与显式渠道复选框。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/factory-content-roots` — Component Factory 现在用 DOM 元素包裹自身输出和调用方选中的局部组件，直接子元素选择器和空元素选择器的匹配结果随之改变。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/forge-local-changes-head` — forgePanel.diffBases 与 forgePanel.localCommits 在 Session 之后新增 head 参数。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/forge-review-lists-host-scope` — forgePanel.reviewLists 的仓库参数要带主机，ForgeReviewHost 新增必填的 signIn。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/forge-viewer-list-rows` — ChangeRequestSummary 去掉 closingIssues 与 closingIssuesTruncated。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/headless-session-preset` — 自定义 headless profile 按 ID 恢复 Session 时需要 agent preset 注册表。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/hoc-slot-children-outlet` — Web Client 的 hoc 层转发的 children 现在位于一个 DOM 元素内，影响直接子元素与兄弟元素选择器。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/list-item-roots` — list slot 的输出现在位于行根内，直接子元素选择器、兄弟关系和空态判断都会受到影响。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/office-tools-renamed-document` — dsh-tool-office 包及其 office_render、office_convert、office_recalculate 工具改名为 dsh-tool-document 和 document_render、document_convert、document_recalculate。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/sdk-cordis-inspect` — SDK profile 新增 cordis_inspect 运行时检查工具。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/session-panel-indicators` — 原先依靠会话面板开关把输出元素画成圆点的插件，升级后需要自行设置角标样式。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/slot-class-name-props` — contextMenu.button Factory 与 conversation.hero.brand.mark slot 不再接受调用方传入的 className；菜单按钮改为接受 size。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/theme-standard-prop` — 每个 Slot 组件现在都会收到必需的 useTheme 标准 prop，手工构造的完整 props 需要补上它，插件也不再注入私有主题源。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/voice-input-cloud-default` — 语音输入 Bundle 的识别服务默认值由本地 SenseVoice 改为“自动”：有 DeepSeek 账号或 API Key 时使用 DeepSeek 云端识别。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/windows-cua-identities` — Windows 自动电脑操作在报告共同 AUMID 或可执行文件路径的选择之间共享应用授权，不改变应用 ID。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
- `v0.2.3-alpha.2/workspace-changes-timeout` — workspace-changes.timeoutMs 默认值由 30000 改为 3000，单条 git 命令超过 3 秒的轮次不再显示改动文件卡片。（在 `js/ledger/dsh-ledger.config.json` 的 guides 里加一条 disposition + note）
## 已登记的待修（--allow-known 放行）

- 04-shell-system-bin-sh.patch：安卓没有 bash，回退 /system/bin/sh。0.3 上下文漂移，待重锚
- 05-hardlink-copy-fallback.patch：共享存储 FUSE 无硬链接 → 复制回退。0.3 上下文漂移，待重锚
- 13-attachment-dir-sync-android.patch：附件目录 fsync 只碰应用拥有的目录。0.3 上下文漂移，待重锚
- 19-tool-command-owners.patch：插件 / 命令归属；0.3 上 hunk#2（dsh-tools）漂移待重锚
## 小漂移（能打上但基线在动，下次可能真失败）

- 12-spill-sweep-android.patch：1 处 offset/fuzz
## 逐条补丁

| 补丁 | 判定 | 失败 hunk | 漂移 | 备注 |
|---|---|---|---|---|
| `01-flock-android.patch` | applies | 0 | 0 | flock addon 以 libdsh_flock.so 形式从 nativeLibraryDir dlopen；目标包版本线独立，改 pin 时要复核 |
| `02-require-builtin-expose-internals.patch` | applies | 0 | 0 | require 内置模块，配合 --expose-internals |
| `04-shell-system-bin-sh.patch` | known-broken | 1 | 0 | 安卓没有 bash，回退 /system/bin/sh。0.3 上下文漂移，待重锚 |
| `05-hardlink-copy-fallback.patch` | known-broken | 3 | 0 | 共享存储 FUSE 无硬链接 → 复制回退。0.3 上下文漂移，待重锚 |
| `06-ripgrep-from-path.patch` | applies | 0 | 0 | rg 以 librg.so + files/bin 符号链接提供 |
| `07-android-profile-template.patch` | retired | 0 | 0 | 本项目自带 profile 模板（首次启动写 files/dsh-home/profiles/dsh-mobile），不再往 dsh-official-bundles 塞模板 |
| `09-sharp-wasm-android.patch` | applies | 0 | 0 | sharp 走 wasm 构建，避免原生 addon |
| `10-sdk-extension-methods.patch` | retired | 0 | 0 | SDK stdio 通道相关：AD-3 之下壳不再是 SDK 客户端 |
| `11-sdk-prompt-time-zone.patch` | retired | 0 | 0 | 同上；时区注入改由 plugin-guard 的 prompt section 承担（对齐 0.3 time-context） |
| `12-spill-sweep-android.patch` | applies-with-drift | 0 | 1 | spill 清扫适配应用私有目录 |
| `13-attachment-dir-sync-android.patch` | known-broken | 1 | 2 | 附件目录 fsync 只碰应用拥有的目录。0.3 上下文漂移，待重锚 |
| `14-llm-lite-transport-cause.patch` | applies | 0 | 0 | 第三方模型适配器：代理拒绝时回退直连并写明原因 |
| `15-http-proxy-exclusion-globs.patch` | applies | 0 | 0 | NO_PROXY 通配语义照搬 Android；回环恒直连 |
| `16-llm-lite-usage-null-parse-errors.patch` | applies | 0 | 0 | usage:null 帧与畸形 JSON 容错 |
| `17-llm-lite-reasoning-echo-gateway-compat.patch` | applies | 0 | 0 | 推理内容回显的网关兼容 |
| `18-llm-lite-route-headers-model-access.patch` | applies | 0 | 0 | 路由头与模型访问 |
| `19-tool-command-owners.patch` | known-broken | 1 | 1 | 插件 / 命令归属；0.3 上 hunk#2（dsh-tools）漂移待重锚 |
| `20-plugin-market-fetch-hook.patch` | applies | 0 | 0 | 市场抓取镜像兜底 |
| `21-sdk-prompt-steer.patch` | retired | 0 | 0 | SDK 插话：Web 前端自己管运行中插话 |
| `22-llm-lite-declared-reasoning.patch` | applies | 0 | 0 | 自定义模型声明推理档位 |
| `23-llm-lite-responses-encrypted-reasoning.patch` | applies | 0 | 0 | openai-responses 加密推理项原样回传 |
| `24-proxy-direct-fallback.patch` | applies | 0 | 0 | 代理失败回退直连 |
| `25-sdk-query-plugin-commands.patch` | retired | 0 | 0 | SDK session/query：不走 SDK 通道 |
