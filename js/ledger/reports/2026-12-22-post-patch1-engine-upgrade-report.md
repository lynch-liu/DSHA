# dsh 升级台账报告 · 0.3.0-rc.4（基线 0.2.2-rc.5）

生成时间：2026-12-22T11:51:38.960Z　工作目录：`C:\LOCAL\DSHA\repo\toolchains\out\ledger-stage`

## 结论

[32m✅ 通过——可进入引擎包构建与 stable 通道[0m

| 项 | 数 |
|---|---|
| 补丁：可用 | 16 |
| 补丁：有小漂移（offset/fuzz） | 0 |
| 补丁：**新出现的失败** | 0 |
| 补丁：已登记的待修（known-broken） | 0 |
| 补丁：本项目弃用（retired） | 7 |
| 上游指南：区间内新增 | 83 / 共 283 |
| 指南：无判定 | 0 |
| 指南：判定含糊（not-applicable 未写原因等） | 0 |

## 逐条补丁

| 补丁 | 判定 | 失败 hunk | 漂移 | 备注 |
|---|---|---|---|---|
| `01-flock-android.patch` | [32mapplies[0m | 0 | 0 | flock addon 以 libdsh_flock.so 形式从 nativeLibraryDir dlopen；目标包版本线独立，改 pin 时要复核 |
| `02-require-builtin-expose-internals.patch` | [32mapplies[0m | 0 | 0 | require 内置模块，配合 --expose-internals |
| `04-shell-system-bin-sh.patch` | [33mretired[0m | 0 | 0 | disposed：保留原始上游补丁作来源记录，不应用于 0.3。rc4 已删除 dsh-bash-local 的 execute(spec) 挂点（包改为 dsh-terminal-bash，shell 由配置选择）；改由 profile 的 shellPath/dialect 配置承担，不能把旧 hunk 当已移植代码。 |
| `05-hardlink-copy-fallback.patch` | [33mretired[0m | 0 | 0 | disposed：保留原始上游补丁作来源记录，不应用于 0.3。rc4 的 dsh-fs-local 已改用 dsh-util-file-operations 的暂存写+原子替换，不再通过硬链接发布，原补丁的 link()/EXDEV 挂点消失；附件存储的 link 是另一条去重路径，不等同于本补丁。 |
| `06-ripgrep-from-path.patch` | [32mapplies[0m | 0 | 0 | rg 以 librg.so + files/bin 符号链接提供 |
| `07-android-profile-template.patch` | [33mretired[0m | 0 | 0 | 本项目自带 profile 模板（首次启动写 files/dsh-home/profiles/dsh-mobile），不再往 dsh-official-bundles 塞模板 |
| `09-sharp-wasm-android.patch` | [32mapplies[0m | 0 | 0 | sharp 走 wasm 构建，避免原生 addon |
| `10-sdk-extension-methods.patch` | [33mretired[0m | 0 | 0 | SDK stdio 通道相关：AD-3 之下壳不再是 SDK 客户端 |
| `11-sdk-prompt-time-zone.patch` | [33mretired[0m | 0 | 0 | 同上；时区注入改由 plugin-guard 的 prompt section 承担（对齐 0.3 time-context） |
| `12-spill-sweep-android.patch` | [32mapplies[0m | 0 | 0 | spill 清扫适配应用私有目录 |
| `13-attachment-dir-sync-android.patch` | [32mapplies[0m | 0 | 0 | 附件目录 fsync 只碰应用拥有的目录。已按 0.3.0-rc.4 的 ensureDurableHome / ensureDurableDirectory / syncDirectory 重锚入池 |
| `14-llm-lite-transport-cause.patch` | [32mapplies[0m | 0 | 0 | 第三方模型适配器：传输失败保留并展示底层根因与目标地址（直连回退见 24） |
| `15-http-proxy-exclusion-globs.patch` | [32mapplies[0m | 0 | 0 | NO_PROXY 通配语义照搬 Android；回环恒直连 |
| `16-llm-lite-usage-null-parse-errors.patch` | [32mapplies[0m | 0 | 0 | usage:null 帧与畸形 JSON 容错 |
| `17-llm-lite-reasoning-echo-gateway-compat.patch` | [32mapplies[0m | 0 | 0 | 推理内容回显的网关兼容 |
| `18-llm-lite-route-headers-model-access.patch` | [32mapplies[0m | 0 | 0 | 路由头与模型访问 |
| `19-tool-command-owners.patch` | [32mapplies[0m | 0 | 0 | 插件 / 命令归属。已在 0.3.0-rc.4 作用域注册表上重写：commands/tools 按有效注册解析返回 Loader entry 身份，工具归属随 ToolLayer 遮蔽、限制、释放与 include 保留 |
| `20-plugin-market-fetch-hook.patch` | [32mapplies[0m | 0 | 0 | 市场抓取镜像兜底 |
| `21-sdk-prompt-steer.patch` | [33mretired[0m | 0 | 0 | SDK 插话：Web 前端自己管运行中插话 |
| `22-llm-lite-declared-reasoning.patch` | [32mapplies[0m | 0 | 0 | 自定义模型声明推理档位 |
| `23-llm-lite-responses-encrypted-reasoning.patch` | [32mapplies[0m | 0 | 0 | openai-responses 加密推理项原样回传 |
| `24-proxy-direct-fallback.patch` | [32mapplies[0m | 0 | 0 | 代理失败回退直连 |
| `25-sdk-query-plugin-commands.patch` | [33mretired[0m | 0 | 0 | SDK session/query：不走 SDK 通道 |
