# js/patches · 补丁池

升级台账（`tools/dsh-upgrade-ledger.mjs`）按文件序号串行应用本目录下的补丁。
**补丁本体尚未入仓**——它们移植自 DSH-Android 的安卓适配层，属 M1 引擎侧工作（T002 收尾时随移植提交）。

## 清单（来自 js/ledger/dsh-ledger.config.json · 0.3.0-rc.4 实测判定）

| 文件 | keep | 判定（0.3.0-rc.4） | 说明 |
|---|---|---|---|
| 01-flock-android.patch | ✓ | applies | flock addon 以 libdsh_flock.so 从 nativeLibraryDir dlopen |
| 02-require-builtin-expose-internals.patch | ✓ | applies | require 内置模块，配合 --expose-internals |
| 04-shell-system-bin-sh.patch | ✓ | known-broken | 安卓没有 bash，回退 /system/bin/sh；0.3 上下文漂移，**重锚判定已出**（config.reanchor：dsh-bash-local→dsh-terminal-bash，shell 解析纯配置化，锚到 config.ts shellPath 默认分支） |
| 05-hardlink-copy-fallback.patch | ✓ | known-broken | 共享存储 FUSE 无硬链接 → 复制回退；**重锚判定已出**（0.3 fs 写入路径改用暂存+原子替换，无 link() 挂点；重锚锚 FileOperationHooks 或退役） |
| 06-ripgrep-from-path.patch | ✓ | applies | rg 以 librg.so + files/bin 符号链接提供 |
| 07-android-profile-template.patch | ✗ | retired | 本项目自带 profile 模板 |
| 09-sharp-wasm-android.patch | ✓ | applies | sharp 走 wasm 构建 |
| 10-sdk-extension-methods.patch | ✗ | retired | SDK stdio 通道（AD-3 之下壳不再是 SDK 客户端） |
| 11-sdk-prompt-time-zone.patch | ✗ | retired | 时区注入改由 plugin-guard prompt section 承担 |
| 12-spill-sweep-android.patch | ✓ | applies-with-drift | spill 清扫适配应用私有目录（1 处 offset/fuzz） |
| 13-attachment-dir-sync-android.patch | ✓ | known-broken | 附件目录 fsync；**重锚判定已出**（fsync 链仍在 store.ts，挂点迁到 ensureDurableDirectory walk；stat import 不存在） |
| 14-llm-lite-transport-cause.patch | ✓ | applies | 代理拒绝时回退直连并写明原因 |
| 15-http-proxy-exclusion-globs.patch | ✓ | applies | NO_PROXY 通配语义；回环恒直连 |
| 16-llm-lite-usage-null-parse-errors.patch | ✓ | applies | usage:null 帧与畸形 JSON 容错 |
| 17-llm-lite-reasoning-echo-gateway-compat.patch | ✓ | applies | 推理内容回显的网关兼容 |
| 18-llm-lite-route-headers-model-access.patch | ✓ | applies | 路由头与模型访问 |
| 19-tool-command-owners.patch | ✓ | known-broken | 插件/命令归属；**重锚判定已出**（0.3 归属注册表化：NamedEntries owner/include 所有权，hunk#2 按新语义重写） |
| 20-plugin-market-fetch-hook.patch | ✓ | applies | 市场抓取镜像兜底 |
| 21-sdk-prompt-steer.patch | ✗ | retired | SDK 插话：Web 前端自己管 |
| 22-llm-lite-declared-reasoning.patch | ✓ | applies | 自定义模型声明推理档位 |
| 23-llm-lite-responses-encrypted-reasoning.patch | ✓ | applies | openai-responses 加密推理项原样回传 |
| 24-proxy-direct-fallback.patch | ✓ | applies | 代理失败回退直连 |
| 25-sdk-query-plugin-commands.patch | ✗ | retired | SDK session/query：不走 SDK 通道 |

（03 / 08 无条目；SDK 通道相关 5 条已按 AD-3 弃用。）

## 台账运行前置

```bash
node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --write-report
```

补丁池缺失时工具以退出码 2 报错（fail-closed，不回退 latest）。
