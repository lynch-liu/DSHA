# t35 — permission-presets 组合层根治 · 设备冒烟证据

设备：**真机 d25353bb**（本会话 emulator-5556 未运行；5554 为 native1 共用未触碰；
任务书允许 5556 或真机）。APK：`repo/android/build/shell.apk`（`build.ps1 -CompletePayload`，
payload 16601 文件，含 `node_modules/@dsh-android/android-shell` 与更新后的 profile 补丁）。

## 结果：激活根治在真机生效

| 标记 | t32（修前，t32-boot.log:5） | t35（修后，engine.log.txt） |
|---|---|---|
| permission-presets | `pending (waiting for service: shell)` | **不在** did-not-activate 清单 |
| android-shell 行 | 不存在 | 已挂（permission 不再 pending 的唯一新增 ctx.shell 行） |
| 激活校验抛错 | （未走到） | 无 `the mounted bash executor does not confine` |
| 引擎启动 | — | `dsh web: http://127.0.0.1:8788/?token=…`（engineReady=True） |

修前修后同一口径对照：t32-boot.log 第 5 行 permission pending；t35 engine.log.txt 的
"5 entries did not activate" 清单 = otel failed-import / session-telemetry-otel pending /
spill-local ENOENT / desktop-product-telemetry failed-import / product-analytics pending
——permission 不在其中。

## 修了什么（盘上件）

- `repo/js/packages/android-shell/`（新包）：AndroidShellExecutor extends
  LocalBashExecutor，program=/system/bin/sh，sandboxMode='danger-full-access'。
- `repo/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml`：android-shell 行
  （id-less insert）+ permission 行 preset 表四档（新增 android-app-sandbox：
  danger-full-access + approval ask）。
- `repo/android/build.ps1`：payload 拷贝 android-shell 包；**修复 staging 覆盖缺陷**
  （见下）。
- `repo/docs/T35-android-shell-combination.md`：方案文档（含被否方案与理由）。
- host 单测 5/5 通过（node --test android-shell.spec.mjs）。

## 附带发现（非本卡范围，报队长）

1. **build.ps1 staging 覆盖缺陷（已修）**：`Copy-Item -Recurse -Force` 对已存在
   同名文件实测不覆盖——staging 里 files/dsh-home 停留在 t33 旧版，profile 补丁层
   改动静默不出包。t33 首次拷贝无感，t35 暴露。已改为先删后拷。
2. **edit 工具吃 BOM**：对含中文注释的 .ps1 做 edit 后文件变 UTF-8 无 BOM，
   PowerShell 5.1 解析报 Unexpected token。修法：edit 后重加 BOM（本卡 build.ps1
   两次中招，均已修复）。
3. **spill-local 在 Android 挂**：`mkdtemp '/tmp/dsh-spill-XXXXXX'` ENOENT——
   Android 无 /tmp。permission 激活不受它影响，但 spill 存储在设备上不可用，
   M1 做 shell 工具前要先给它可写根（app filesDir）。
4. otel / product-analytics 失败为可选依赖缺失（@opentelemetry 未打进
   payload），与 permission 链无关。

## 未验

- preset 派生的真实审批链路（approval ask 弹窗）——需要真实命令触发审批，
  M1 真机卡接。
- 方言 ash 安全的实际命令执行（host double 覆盖 argv 构造；真机命令冒烟在
  M1 shell 工具卡）。
