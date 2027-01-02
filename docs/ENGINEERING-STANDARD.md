# DSHA 工程与发布标准（ENGINEERING-STANDARD.md）

> 适用范围：所有人类开发者与 AI Agent 在 `C:\LOCAL\DSHA-v2\repo\` 内的日常开发、分支管理、版本发布与依赖管理。
> 目标：让个人/多 Agent 协作的项目达到**可复现、可回滚、可审计**的正规 Android 工程标准，同时避免过度官僚化。

---

## 1. Git 分支策略（轻量 GitHub Flow）

- **`main` 永远健康**：`main` 上的每一次提交都应保证「能编译、单元测试全绿、无密钥泄露、无半成品代码」。
- **所有工作走短分支**：
  - `feat/<简短名>`：新功能（例如 `feat/screen-type`）
  - `fix/<简短名>`：缺陷修复（例如 `fix/x86-libnode-abi`）
  - `chore/<简短名>`：整理、重构、依赖、CI（例如 `chore/workspace-reorg`）
  - `docs/<简短名>`：仅文档更新
- **禁止**在 `main` 上直接堆实验代码或长期保留大量未提交修改；实验性验证放独立分支或 `spike/` 目录。
- **合并前检查**：PR/合并前必须通过 CI 门禁，禁止用 `--no-verify` 或篡改断言绕过门禁。

## 2. 提交信息规范（Conventional Commits）

格式：`<type>(<scope>): <简明摘要>`

常用 `type`：
- `feat`（新功能）、`fix`（修 Bug）、`refactor`（重构）、`test`（测试）
- `docs`（文档）、`chore`（工程/脚本/清理）、`ci`（CI 流程）、`build`（构建/依赖）

示例：
- `fix(build): copy matching ABI libnode.so into x86_64 slot`
- `fix(preload): preserve callback argument when wrapping execFile`
- `docs(prd): sync PRD with post-M4.3 implementation`

**禁止**把无关改动、临时输出或二进制大包混进同一个提交。

## 3. 版本号与 `CHANGELOG.md` 规范

- **应用版本（Semantic Versioning）**：`MAJOR.MINOR.PATCH`（如 `0.2.0`），预发布版用 `-alpha.1` / `-beta.1` / `-rc.1`。
  - `MAJOR`：不兼容架构或数据格式大改（1.0 正式版后启用）。
  - `MINOR`：向后兼容的新功能（如新增 `screen_type`、数据外置）。
  - `PATCH`：向后兼容的缺陷修复。
- **`versionCode` 严格单调递增**：每次对外发版 APK 的 `versionCode` 必须 `+1`（哪怕只修了一个小 Bug），确保 Android 覆盖安装升级正常。
- **引擎版本独立管理**：引擎包 `engine-v<dshVersion>`（当前 `0.4.0-rc.1`）通过 Ed25519 签名清单独立发布，清单中的 `minShellVersionCode` 与壳版本解耦校验。
- **`CHANGELOG.md`**：每个合入 `main` 的用户可见变更写入 `[Unreleased]`；发版时重命名为 `[x.y.z] - YYYY-MM-DD`。

## 4. 自动化发布流水线（目标态）

1. 在 `main` 上更新版本号、`versionCode` 与 `CHANGELOG.md`。
2. 打 Git Tag：`git tag -a vX.Y.Z -m "Release vX.Y.Z"` 并推送。
3. GitHub Actions 自动执行：编译 → 单元测试 → APK 构建与签名校验（G1 签名 / G2 结构与双 ABI ELF `e_machine` / G3 体积报告）→ 生成 `SHA-256` 校验和 → 创建 GitHub Release 并上传资产。
4. 生产签名私钥**绝不入库**（仅放 `../private/` 或 GitHub Encrypted Secrets）。

## 5. 依赖与插件锁版规范

- **禁止构建期无条件拉 `npm latest`**：将 `android/ci/preinstall-plugins.mjs` 升级为读取锁版清单 `plugins.lock.json`（固定包名、精确版本号、预期完整性哈希）。
- 升级预装插件必须是一个**显式的独立 PR/提交**（更新锁文件 + 跑兼容性检查 + 更新 `CHANGELOG.md`），保证任何历史 Tag 都能重新构建出相同的 APK。
- 第三方插件运行在应用 UID 下（无逐插件沙箱），预装阶段必须保留 `--ignore-scripts`。

## 6. Gradle 迁移规范（阶段三目标）

当前 `android/build.ps1`（465 行无 Gradle 脚本）存在硬编码本机路径、难以 IDE 调试、易出现 ABI 拷贝失误等结构问题。阶段三按以下原则平滑迁移为 **Gradle（Kotlin DSL）**：
- 使用 `gradle/libs.versions.toml` 集中管理依赖版本。
- 通过 `local.properties` 或环境变量定位 SDK/NDK（**禁止**写死 `C:\Users\ishan\...`）。
- 使用原生 `splits.abi`（或 App Bundle）管理 `arm64-v8a` / `x86_64` 分包，杜绝手动拷贝 `.so` 造成的架构混包。
- 使用 `CMake` / `externalNativeBuild` 构建 `libdshshell.so` 与 `libbili_node.so`。

## 7. 敏感信息与目录卫生

- **仓库外隔离**：所有私钥（`*.pem`、`*.key`、`*.keystore`）、凭据（`.credentials.yaml`、`tokens`、`Cookies`）统一存放于 `../private/`。
- **提交前自检**：确认 `git diff --cached` 不含密钥、私钥路径密码或本机临时文件。
- **临时产物不留根目录**：脚本与测试输出一律写入 `.tmp/`（已 `.gitignore`）或在任务结束后清理，保持工作区长期整洁。
