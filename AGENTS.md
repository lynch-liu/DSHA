# DSHA Agent 总入口指南（AGENTS.md）

> 适用范围：Antigravity、DeepSeek Harness（DSH）、Claude Code、Codex 及所有人类协作者。
> 本文件是 **唯一总入口（薄索引）**，只放当前真相、红线规则和文档地图；进度细节看 [`docs/STATUS.md`](docs/STATUS.md)，历史归档看 [`docs/archive/INDEX.md`](docs/archive/INDEX.md)。

## 1. 新 Agent 接手 3 步检查

1. **先读真相**：本文件 → [`docs/STATUS.md`](docs/STATUS.md) → [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)（顶部实现快照）。
2. **再查记忆**：访问本地 Hindsight 记忆库 `http://localhost:8888` / 银行 `coding-agent::DSHA`（优先读 mental-model 页面；若与代码冲突，以代码为准并回写 `Correction:` 文档）。
3. **确认分支与边界**：确认当前 Git 分支（不在 `main` 直接堆实验代码），确认改动不触碰下列红线。

---

## 2. 项目速览（当前已核实状态）

- **目标**：把 **DeepSeek Harness（dsh）** 桌面版完整移植到 Android，提供原生 Web UI、社区插件生态与 Shizuku + 无障碍手机控制能力。
- **远程仓库**：`https://github.com/lynch-liu/DSHA.git`（GitHub 公开仓，主分支 `main`，最新发布 **`v0.2.0`**）。
- **包名与版本**：`com.dsh.shell` / 应用名 `DSHA` / `AndroidManifest.xml` 源码 `0.1.0-dev`（构建期由 `build.ps1` 自动注入 `0.2.0-<sha>` 与递增 `versionCode`）；`minSdk 34`（Android 14+）/ `targetSdk 36`。
- **引擎基线**：`@deepseek-ai/dsh` **`0.4.0-rc.1`**，内嵌自建 bionic `libnode.so`（Node `>=24.22.3`）；profile 技术标识保留 `dsh-mobile`。
- **当前运行架构**：`:engine` 前台服务（[`EngineService.kt`](android/src/com/dsh/shell/EngineService.kt)）同进程通过 `android/jni/dshshell.c`（`libdshshell.so`）`dlopen` `libnode.so` 运行引擎；`android/jni/node_runner.c` 编译为 `libbili_node.so` 供插件子进程与 `pnpm` 启动；UI 为全屏 `WebView` 宿主（[`MainActivity.kt`](android/src/com/dsh/shell/MainActivity.kt)），能力桥经 `DSH_BRIDGE_FD` socketpair JSON-RPC 2.0 通信。
- **里程碑进展**：M0–M4.3 及工程整理阶段一、阶段二核心缺陷修复已完成，**`v0.2.0` 已合并 `main` 并发布**（下一步：中文输入 `screen_type`、三层文件系统安全锁、`Documents/DSHA/` 外置 `HOME` 与经验记忆闭环）。

---

## 3. 不可触碰的红线（最高优先级）

> 源自历史 `工作要求.md`（已归档于外层 `../archive/boards/工作要求.md`），对所有 Agent 与子代理强制生效：

1. **严禁触碰用户目录与 `.dsh`**：未经用户逐次明确授权，不得对 `C:\Users\ishan`（尤其是 `C:\Users\ishan\.dsh`）执行写入、删除、移动、重命名、改 ACL/权限或任何清理脚本（禁止 `robocopy /MIR`、`Remove-Item` 用户目录等）。只读核对仅限明确目的。
2. **密钥与凭据严禁入仓**：签名私钥与恢复凭据仅存放于仓库外 `../private/`（Ed25519 生产密钥 `keyId=dsh-prod-20261228`）。禁止打印、日志输出或提交任何密钥/token/Cookie。
3. **路径白名单**：一切临时文件与脚本写入必须落在工作区 `C:\LOCAL\DSHA\` 内，不得写入用户目录或系统临时目录。
4. **真机高危操作先确认**：执行 `pm clear`、卸载覆盖、刷机或修改系统设置前，必须先向用户说明影响并获得确认。
5. **如实报告，严禁造假**：未实测的能力不得宣称已完成；测试失败不得篡改断言凑绿灯；发现缺陷如实记录到 [`docs/STATUS.md`](docs/STATUS.md)。

---

## 4. 文档、代码与工具地图

### 4.1 仓库内文档（`repo/docs/`）

| 路径 | 职责 |
| --- | --- |
| [`docs/PRD.md`](docs/PRD.md) | 唯一活需求文档（由原 v2 迁移，待下一轮与 QA 同步修订） |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | 进程模型、模块职责与热更新边界 |
| [`docs/SECURITY.md`](docs/SECURITY.md) | 安全边界、回环鉴权、LAN 与权限模型 |
| [`docs/STATUS.md`](docs/STATUS.md) | 当前进度、已知缺陷、已验证边界（≤1 页） |
| [`docs/ROADMAP.md`](docs/ROADMAP.md) | 产品方向与工程升级四阶段路线图 |
| [`docs/ENGINEERING-STANDARD.md`](docs/ENGINEERING-STANDARD.md) | Git 分支、提交、版本号、Changelog、发版与插件锁版规范 |
| [`docs/QA-STANDARD.md`](docs/QA-STANDARD.md) | Android 测试金字塔与 YAML → JUnit/Espresso 迁移规范 |
| [`docs/decisions/README.md`](docs/decisions/README.md) | ADR 决策库索引（`D-3`–`D-12` 生效状态） |
| [`docs/runbooks/`](docs/runbooks/) | 操作手册：真机调试 / 引擎发版 / GitHub 发版 / CI Runner / 环境要求 / 备份恢复 |
| [`docs/archive/INDEX.md`](docs/archive/INDEX.md) | 仓库内历史旧文档归档索引 |
| [`CHANGELOG.md`](CHANGELOG.md) | 版本更新日志（Keep a Changelog 格式） |

### 4.2 代码与关键脚本

| 路径 | 说明 |
| --- | --- |
| `android/src/com/dsh/shell/` | Kotlin 壳层源码（WebView、EngineService、CapabilityHub、DeviceShell、TriggerHub、Settings 等） |
| `android/jni/` | 原生入口：`dshshell.c`（`libdshshell.so`）、`node_runner.c`（`libbili_node.so`） |
| `android/preload/android-env.cjs` | 引擎启动预加载（`HOME`/`TMPDIR`、pnpm 注入、`linker64`/proot 透明包装） |
| `android/build.ps1` | 当前无 Gradle 构建脚本（计划在阶段三迁移为标准 Gradle 工程） |
| `android/test/` | 现有 15 个 JVM 测试/检查文件（后续并入 JUnit 标准测试套件） |
| `android/ci/` | `preinstall-plugins.mjs`、`verify-source-gate.mjs`、`release-shell.ps1` |
| `engine/` | 引擎打包脚本、预编译 `libnode.so`、受信公钥 `trusted-keys/` |
| `js/` | 内置 JS 插件（`plugin-device`、`android-shell`、`plugin-android-settings`、`plugin-auto-approval`）与 `js/patches/` 补丁池 |
| `qa/` | 旧 YAML 测试体系（**已冻结**：不再新增 YAML，见 [`docs/QA-STANDARD.md`](docs/QA-STANDARD.md)） |
| `spike/` | 历史技术预研代码与实测报告（非生产代码） |

### 4.3 仓库外目录（`C:\LOCAL\DSHA\`）

- `../private/`：生产签名私钥与隔离凭据（严禁入 Git）。
- `../env/`：`dsh-src`、`ref`、`tools`、`emu-home`、`.build*`、`.pnpm-store`、`artwork`、`knowledge-base`、`.agent-teams`。
- `../archive/INDEX.md`：从原根目录归档的 170 项历史脚本、日志、临时目录与旧看板。
- **旧工作区只读备份**：`C:\LOCAL\DSHA-Archived\` 保持冻结，请勿再向其中写入。

---

## 5. Git 工作流与 Hindsight 记忆联动

- **分支与提交**：`main` 永远保持可编译、可装机、门禁全绿；新工作建短分支（`feat/`、`fix/`、`chore/`、`docs/`），提交遵循 Conventional Commits（详见 [`docs/ENGINEERING-STANDARD.md`](docs/ENGINEERING-STANDARD.md)）。
- **发版与插件**：见 [`docs/ENGINEERING-STANDARD.md`](docs/ENGINEERING-STANDARD.md) 与 [`docs/runbooks/`](docs/runbooks/)。
- **Hindsight 记忆库**：
  - 服务地址：`http://localhost:8888` ｜ 银行名：`coding-agent::DSHA`
  - 若当前会话无 `hindsight_*` MCP 工具，直接调用 HTTP API（`/v1/default/banks/coding-agent::DSHA/mental-models`、`POST /memories`）。
  - 优先读取 mental-model 页面（快），召回查询设充足超时；若发现记忆与代码矛盾，**必须**写入标题为 `Correction: <主题>` 的纠偏记录。
  - 在回答中使用了记忆信息时，显式标注来源：`🧠 From Hindsight memory (<页面名>): ...`。

---

## 6. 沟通与决策规范

- 用户是非职业开发者：**所有需要用户拍板的事项，必须用大白话说明背景、风险、可选方案（含利弊）以及明确的推荐项**，禁止只丢一两句生硬结论。
- 动手做高风险重构或不可逆操作前，先确认范围与影响。
