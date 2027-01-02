# DSHA 当前状态（STATUS.md）

> 最后核实：2027-01-02（`C:\LOCAL\DSHA\`，已合入主分支 **`main`** 并发布 **`v0.2.0`**；旧工作区归档于 `C:\LOCAL\DSHA-Archived\`）
> 本文件只记录**当前真实状态、已知缺陷与未验证边界**，控制在 1 页以内；历史流水已归档至 [`docs/archive/`](archive/INDEX.md) 与外层 `../archive/boards/`。

## 1. 当前基线

| 项 | 值 |
| --- | --- |
| 仓库 / 分支 | `https://github.com/lynch-liu/DSHA.git`（主分支 `main`，发布标签 **`v0.2.0`**；`feat/ui-streamline` 已快进合入 `main`） |
| 引擎基线 | `@deepseek-ai/dsh` **`0.4.0-rc.1`**（内嵌 Node `>=24.22.3` bionic `libnode.so`） |
| 壳包名 / SDK | `com.dsh.shell` / `minSdk 34`（Android 14+）/ `targetSdk 36`；`build.ps1` 按 Git 提交自动注入版本号（最新正式发布 **`DSHA-v0.2.0.apk`**：代码基线 `d81a83f`、`versionCode=294`、干净单 ABI `arm64-v8a` **`488.5 MB`**） |
| 签名状态 | 已统一回项目正式调试钥匙 `android/build/debug.keystore`（SHA-256 `68010003...`） |
| 决策记录 | 最新拍板 **[`D-13`](decisions/D-13-external-home-documents-dsha.md)**：锁定外置 `HOME` 为 `Documents/DSHA/`（动静分离，关闭 `O-4`） |
| 主测试设备 | OnePlus 7T Pro（`d25353bb`，LineageOS 24 / API 37，专职测试机）；OPPO Find N3（ColorOS）登记为后续 OEM 验证机（见 [`QA-STANDARD.md`](QA-STANDARD.md) v2.0） |
| 敏感文件状态 | 原根目录 `.credentials.yaml.*`、`.qa-fixture-key.pem` 已隔离至 `../private/recovered-root-secrets/`；OnePlus 7T Pro 备份快照保存于 `../private/device-backup-2027-01-02/`（均不入 Git） |

## 2. 最新验证结果（2027-01-02 · `shell-ui-v2.apk` · `d81a83f`）

- **L0/L1 全绿**：`verify-source-gate` **69/69**；`android-env` 单测（rootfs + link 14/14 + 新增 spawn/elf/open_file 16/16）；`plugin-android-settings` `host-check` **45/45**；`capability` **10/10**；三语校验 `en=zh=ru=390`（俄语零中文）；Kotlin JVM 单测 **13/13**（新增 `PermissionMatchTest`），已全部接入 `.github/workflows/ci.yml`。
- **L2 包体硬门禁**：`verify-apk-gate (shell-ui-v2.apk)` **47/47 PASS**；**0 个 `x86_64` 残留**（体积从 `609.8 MB` 瘦身至 **`488.5 MB`**，省下 `121.3 MB`）；V3 签名 `68010003...` 通过。
- **L4 真机无损覆盖验证（OnePlus 7T Pro，`adb install -r --no-incremental`）**：
  - 亮屏解压 `88,362` 文件仅 **`33.0s`**（比息屏休眠态 `332.6s` 快 10 倍，后续可通过解压期持 `PARTIAL_WAKE_LOCK` 锁住高速体验）；端口保持 `23393`，登录账号（`Lynch`）、皮肤、历史会话全部完整保留，零崩溃。
  - **权限页**：`Termux 集成` 与旧「完整权限页」入口已移除；`Shizuku·ADB` 重复英文提示已消除（绿点就绪 `13.6.0`）；**7/7 运行时权限 + 全部 13/13 项系统权限（含无障碍、通知使用权、修改系统设置）均正确显示绿点 `已授权`**；滚动内容不再压住顶部时间栏。
  - **App 经验记忆页**：改为仅展示已有记录的 App（当前空状态提示简洁清晰）。
  - **Web 设置页「打开配置文件」端到端**：点击后经 `dsh-native-command` 补丁 → `android-env.cjs` → `ControlChannel` → `ConfigViewerActivity` 成功弹出内置深色等宽编辑器打开 `cordis.patch.yml`（支持编辑保存、复制路径、分享）。

## 3. 已知缺陷（待后续阶段处理）

1. ~~`build.ps1` 双 ABI `libnode.so` 混包与旧 `build/lib/` 残留~~ → **✅ 已修复**（`8c6079e` + `shell-ui-v2.apk` 实测 `0` 残留）。
2. ~~`android-env.cjs` `child_process` 透明层缺陷~~ → **✅ 已修复**（`d81a83f`：`patchedExecFile` 保留回调、`splitLeadingShellCommand` 支持 env 前缀与引号路径、`isUnderHomeBin` `resolve`+`realpathSync`、`readElfType` 校验 `EI_CLASS`/`e_machine`，并补齐 16/16 回归单测）。
3. ~~CI 门禁缺少编译、单测与包体校验~~ → **✅ 已修复**（`d81a83f`：`.github/workflows/ci.yml` 已接入 `android-env-spawn-test.cjs` 与 `run-host-tests.ps1` 13 套 JVM 单测；`verify-apk-gate.mjs` 已补齐全 ABI ELF 校验）。
4. **预装插件未锁版本**：`android/ci/preinstall-plugins.mjs` 每次构建动态解析 npm `latest`（待改 `plugins.lock.json`）。
5. **仓库内 3 个历史追踪的 `.credentials.yaml` 文件**：`files/dsh-home/profiles/dsh-mobile/.credentials.yaml`（35 B）与 `spike/tools/t76/verify/scratch-{A,C}/home/.credentials.yaml`（各 309 B），待核查清理。
6. **APK 体积与息屏首启解压**：干净单 ABI 包当前 `488.5 MB`；息屏态解压可能被系统降频到 ~5.5 分钟（建议首启解压期间申请 `PARTIAL_WAKE_LOCK` + `KEEP_SCREEN_ON` 保持 ~33s）。
7. ~~`android/build.ps1` 硬编码 `dsh-src` 路径~~ → **✅ 已修复**（`8c6079e`）。
8. ~~权限误报 / Termux / 旧入口 / App 笔记平铺 / 配置文件无法打开~~ → **✅ 已修复**（`d81a83f` + `shell-ui-v2.apk` 真机目检全绿）。

## 4. 未验证边界（如实登记）

- **真实 `untrusted_app` UID 下的 `proot` `ptrace` 行为**：M4.2 spike 仅在 `shell` uid（2000）验证，仍需在真实应用进程内补测。
- **真实 Debian/debootstrap rootfs / 16 KB 内存页设备 / 多 OEM ROM（OPPO Find N3 ColorOS 等）**：均尚未实测。
- **仓库内仍有 `109` 个历史未跟踪文件**（108 个在 `spike/`、1 个在 `engine/`），刻意不批量提交，留待用户确认。
