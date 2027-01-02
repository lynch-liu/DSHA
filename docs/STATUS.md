# DSHA 当前状态（STATUS.md）

> 最后核实：2027-01-02（`C:\LOCAL\DSHA\`，分支 `feat/ui-streamline` 基于 `chore/workspace-reorg`；旧工作区归档于 `C:\LOCAL\DSHA-Archived\`）
> 本文件只记录**当前真实状态、已知缺陷与未验证边界**，控制在 1 页以内；历史流水已归档至 [`docs/archive/`](archive/INDEX.md) 与外层 `../archive/boards/`。

## 1. 当前基线

| 项 | 值 |
| --- | --- |
| 仓库 / 分支 | `https://github.com/lynch-liu/DSHA.git`（`main` 基线 `8a3e6ce`，当前分支 `feat/ui-streamline`） |
| 引擎基线 | `@deepseek-ai/dsh` **`0.4.0-rc.1`**（内嵌 Node `>=24.22.3` bionic `libnode.so`） |
| 壳包名 / SDK | `com.dsh.shell` / `minSdk 34`（Android 14+）/ `targetSdk 36`；`AndroidManifest.xml` 源码为 `0.1.0-dev`/`1`，**`build.ps1` 构建期已自动按 Git 提交注入动态版本**（最新验证包 `shell-ui-v1.apk`：`0.2.0-ad31fa7-dirty`、`versionCode=292`） |
| 签名状态 | 已于 2027-01-02 统一回项目正式调试钥匙 `android/build/debug.keystore`（SHA-256 `68010003...`，替换掉此前 `DSHA-integrate` 临时目录生成的一次性签名 `fda3f2c6...`） |
| 主测试设备 | OnePlus 7T Pro（`d25353bb`，LineageOS 24 / API 37，专职测试机）+ 模拟器 API 35（`x86_64`）；OPPO Find N3（ColorOS）登记为后续 OEM 验证机（见 [`QA-STANDARD.md`](QA-STANDARD.md) v2.0） |
| 已完成里程碑 | M0–M4.3、工作区规范化、[`PRD.md`](PRD.md) v3.2、[`QA-STANDARD.md`](QA-STANDARD.md) v2.0、`feat/ui-streamline` 第一批界面精简与真机双模式验收 |
| 敏感文件状态 | 原根目录 `.credentials.yaml.*`、`.qa-fixture-key.pem` 已隔离至 `../private/recovered-root-secrets/`；OnePlus 7T Pro 备份快照保存于 `../private/device-backup-2027-01-02/`（均不入 Git） |

## 2. 本轮已验证结果（2027-01-02 · `shell-ui-v1.apk`）

- **L2 包体校验**：V3 签名通过；5 个 `lib/arm64-v8a/*.so` 均为 `0x00B7`（`EM_AARCH64`）；`assets/engine/`（含 `proot`、`bundled-android-plugins.zip`）与 `shizuku.apk` 齐全。发现并修复 `build.ps1` 未清理旧 `build/lib/` 导致 `-Arm64Only` 混入旧 `x86_64` 残留（+121 MB）的问题，下次打包生效。
- **L4 双模式真机验收（OnePlus 7T Pro）**：
  - **洁净全新安装态**：引擎解压 `88,362` 文件 + `DSH_HOME` 迁移 + 首次启动全通（零崩溃）；`"engine ready"` 顶部条已隐藏；新版 4 分组设置首页、`权限` 子页、`引擎` 子页及两个深色弹窗（局域网访问 / 引擎上次失败原因）实测正常弹出且对齐整洁。
  - **ADB 一键授权验证**：`pm grant`（7 项）、`appops set`（4 项）、电池白名单、通知监听、无障碍服务均返回 `rc=0` 且系统生效；Shizuku 服务端在线（`13.6.0`），客户端单应用授权需首次点按。
  - **备份还原态**：保留新 `engine-*` 与 `bin`/`rootfs` 后还原 `93 MB` 快照，冷启仅 **`6.9s`** 就绪，历史会话（`"问候与回应"`）、`dsh-claude-style` 皮肤与模型配置恢复正常，零崩溃。

## 3. 已知缺陷（待阶段二/三修复）

1. ~~`build.ps1` 双 ABI `libnode.so` 混包缺陷（`D-QA-10①`）~~ → **✅ 已在 `feat/ui-streamline` 修复**（按 ABI 取 `prebuilts\$abi\libnode.so.stripped` + `Assert-ElfMachine` + 构建前清理旧 `build/lib/`）。
2. **`android-env.cjs` `child_process` 透明层缺陷**：`patchedSpawn` 在改写 `execFile` 时丢回调 `cb`；`wrapShellCommand()` 仅解析首个空白 token；`isUnderHomeBin()` 未做 `realpathSync()` 规范化；`readElfType()` 未校验 `EI_CLASS`/`e_machine`。
3. **CI 门禁缺少编译、单测与包体校验**：`.github/workflows/ci.yml` 尚未编译 Kotlin、未跑 `android/test/` 下 15 个 JVM 测试、也未校验 APK 包体/ELF 架构。
4. **预装插件未锁版本**：`android/ci/preinstall-plugins.mjs` 每次构建动态解析 npm `latest`（需改 `plugins.lock.json`）。
5. **仓库内 3 个历史追踪的 `.credentials.yaml` 文件**：`files/dsh-home/profiles/dsh-mobile/.credentials.yaml`（35 B）与 `spike/tools/t76/verify/scratch-{A,C}/home/.credentials.yaml`（各 309 B），待核查清理。
6. **APK 体积与首启解压耗时**：本包因旧 `x86_64` 残留为 `609.8 MB`（下次干净 `arm64-v8a` 约 `488 MB`）；**新用户首启总耗时约 `8 min`**（`88,362` 文件逐个 `fsync` 解压占 `332.6s`，`DSH_HOME` 迁移 `68s`，首启 Node `77s`），待重点优化。
7. ~~`android/build.ps1` 硬编码 `dsh-src` 路径待更新~~ → **✅ 已在 `feat/ui-streamline` 修复**（支持 `DSHA_PNPM_CJS` → `env\dsh-src\...` → `.pnpm` 物理目录 → staging 回退链，且加自拷贝保护）。
8. **实机新发现的 2 处 UI/权限细节缺陷**：
   - `SettingsActivity.kt` 的 `COMPONENT_ACCESSIBILITY` / `COMPONENT_NOTIF_LISTENER` 仅匹配短格式 `com.dsh.shell/.Dsh...`，漏判 ADB/系统写入的长格式 `com.dsh.shell/com.dsh.shell.Dsh...`。
   - `PermissionActivity.kt` 仍为旧版开发态布局，且 `所有文件访问` / `修改系统设置` 等状态与 `SettingsActivity.statusOf()` 不一致（待统一）；`Shizuku·ADB` 卡片副标题重复显示英文提示行。

## 4. 未验证边界（如实登记）

- **真实 `untrusted_app` UID 下的 `proot` `ptrace` 行为**：M4.2 spike 仅在 `shell` uid（2000）验证，仍需在真实应用进程内补测。
- **真实 Debian/debootstrap rootfs / 16 KB 内存页设备 / 多 OEM ROM（OPPO Find N3 ColorOS 等）**：均尚未实测。
- **仓库内仍有 `109` 个历史未跟踪文件**（108 个在 `spike/`、1 个在 `engine/`），刻意不批量提交，留待用户确认。
