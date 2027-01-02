# DSHA 当前状态（STATUS.md）

> 最后核实：2027-01-02（`C:\LOCAL\DSHA\`，整理分支 `chore/workspace-reorg`；旧工作区归档于 `C:\LOCAL\DSHA-Archived\`）
> 本文件只记录**当前真实状态、已知缺陷与未验证边界**，控制在 1 页以内；历史流水已归档至 [`docs/archive/`](archive/INDEX.md) 与外层 `../archive/boards/`。

## 1. 当前基线

| 项 | 值 |
| --- | --- |
| 仓库 / 分支 | `https://github.com/lynch-liu/DSHA.git`（基线提交 `8a3e6ce`，整理分支 `chore/workspace-reorg`） |
| 引擎基线 | `@deepseek-ai/dsh` **`0.4.0-rc.1`**（内嵌 Node `>=24.22.3` bionic `libnode.so`） |
| 壳包名 / SDK | `com.dsh.shell` / `minSdk 34`（Android 14+）/ `targetSdk 36` / `versionName 0.1.0-dev` |
| 主测试设备 | OnePlus 7T Pro（`d25353bb`，LineageOS 24 / API 37）+ 模拟器 API 35（x86_64） |
| 已完成里程碑 | M0–M4.3（含 `linker64` 穿墙与 `proot` 集成） |
| 敏感文件状态 | 原根目录 `.credentials.yaml.*`、`.qa-fixture-key.pem` 已隔离至仓库外 `../private/recovered-root-secrets/` |

## 2. 已知缺陷（待阶段二优先修复）

1. **`build.ps1` 双 ABI `libnode.so` 混包缺陷（`D-QA-10①`）**：`android/build.ps1` 中 `$Prebuilts` 硬编码指向 `arm64-v8a`，执行 `-DualAbi` 时会把 arm64 版 `libnode.so.stripped` 错误拷贝进 `lib/x86_64/libnode.so`；且 `libbili_node.so` 仅对 `arm64-v8a` 编译。
2. **`android-env.cjs` `child_process` 透明层缺陷**：
   - `patchedSpawn` 在改写 `execFile(file, args, options, cb)` 时会丢失回调参数 `cb`。
   - `wrapShellCommand()` 仅解析首个空白分隔 token，含空格引号路径、环境变量前缀或管道命令会被跳过。
   - `isUnderHomeBin()` 未做 `path.resolve()`/`realpathSync()` 规范化；`readElfType()` 未校验 `EI_CLASS`/`e_machine`。
3. **CI 门禁缺少编译、单测与包体校验**：`.github/workflows/ci.yml` 当前跑源码正则门禁、部分 JS 单测与 `audit-matrix`，但**未编译 Kotlin、未跑 `android/test/` 下 15 个 JVM 测试、也未校验 APK 包体/ELF 架构**（`a781af9` 移除了 `host-engine`）。
4. **预装插件未锁版本**：`android/ci/preinstall-plugins.mjs` 每次构建动态解析 npm `latest`，导致构建不可复现且增加供应链风险。
5. **仓库内存在 3 个历史追踪的 `.credentials.yaml` 文件**：`files/dsh-home/profiles/dsh-mobile/.credentials.yaml`（35 B）与 `spike/tools/t76/verify/scratch-{A,C}/home/.credentials.yaml`（各 309 B），需核查确认仅为空模板/测试占位，后续清理或加 `.gitignore`。
6. **APK 体积偏大**：当前 `shell.apk` 约 560 MB+（双 ABI `libnode.so` + 未压缩全量 `engine.zip`），需按 ABI 分包并评估瘦身方案。
7. **`android/build.ps1` 硬编码路径待更新**：工作区整理后 `dsh-src` 已迁至 `C:\LOCAL\DSHA\env\dsh-src\`，需在阶段二同步更新 `build.ps1` 中的 `C:\LOCAL\DSHA\dsh-src\...` 路径引用。

## 3. 未验证边界（如实登记）

- **真实 `untrusted_app` UID 下的 `proot` `ptrace` 行为**：M4.2 spike 仅在 `shell` uid（2000）验证，仍需在真实应用进程内补测。
- **真实 Debian/debootstrap rootfs**：目前仅验证了最小 bionic rootfs 与 `apt-stub`，不代表完整 Linux `apt`/`git`/`python`/`node-gyp` 生态均可用。
- **16 KB 内存页设备**：当前仅在 4 KB 页真机测试（构建侧 `PT_LOAD` 已按 `0x4000` 对齐）。
- **其他厂商 ROM（ColorOS/HyperOS/OneUI）与 Play 审查**：`linker64` 穿墙仅在 LineageOS 24 / API 37 与 API 35 模拟器验证。
- **PRD 与 QA 整顿**：用户已确定在工作区整理完成后，下一轮对 [`docs/PRD.md`](PRD.md) 与 QA 体系进行系统修正更新。

## 4. 下一步

- 见 [`docs/ROADMAP.md`](ROADMAP.md)（阶段二：修缺陷与补 CI 门禁 → 阶段三：Gradle 与 JUnit/Espresso 迁移 → 阶段四：核心产品能力落地）。
- 仓库内仍有 `109` 个历史未跟踪文件（108 个在 `spike/`、1 个在 `engine/`），本次整理分支刻意**不**批量提交，留待用户确认清理或留档策略。
