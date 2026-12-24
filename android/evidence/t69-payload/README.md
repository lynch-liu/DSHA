# t69 载荷侧核对（native2，2026-12-24）

任务：t69 连接层验收换 T101/T102 完整载荷——确认哪只 APK 是完整载荷壳，产出装机口径。

## 结论（先说答案）

**无需重建。agent-16 用 `repo/android/build/shell-t69.apk`**（今日 14:19 出包，已签名）。

- 路径：`C:\LOCAL\DSHA\repo\android\build\shell-t69.apk`
- sha256：`538d266c6787884e438529ecf4ce2d065f85b3c1d2d592e547fdebd3fe4a346d`
- 大小：213,169,209 B
- 签名：V3.0（CN=DSH Dev debug keystore，apksigner verify 通过）
- badging：`package=com.dsh.shell`、launchable=`com.dsh.shell.MainActivity`——与 smoke.ps1 的 `am start -n com.dsh.shell/.MainActivity` 匹配
- dex 已含 t64 修复（`setDomStorageEnabled`、`unsafe-eval`、`ws://localhost`、`CSP meta injected` 字符串实证）

## 载荷口径（如实，不夸大）

**engine.zip sha256 与 t10 不逐字节一致——也不可能一致**：t10 的 engine.zip（`22ada28d0f500f2b…`，24,108,644 B，3260 条）只是 node_modules 闭包（T102 ENGINE-CONTRACT 口径），无 bin/dsh.mjs、无 bundles/dsh-mobile、无 files/dsh-home、无 @dsh-android 插件——单独装不了机。壳装载载荷 = t10 闭包 + 壳层附加件，静态证明为**内容超集**：

| 核对项 | 结果 |
|---|---|
| staging node_modules/@deepseek-ai 包 | 389 ⊇ t10 engine-tree 的 364，**版本差异 0**（dsh-api-gateway / dsh-api-remote-access 均 0.3.0-rc.4，与 t10 一致） |
| api 数据层行 | `node_modules/@deepseek-ai/dsh-base/cordis.patch.yml` 含 `typert-gateway → @deepseek-ai/dsh-api-gateway`、`remote-access → @deepseek-ai/dsh-api-remote-access`（均无 disabled） |
| profile bundles | `@deepseek-ai/dsh-base` / `dsh-web-app` / `dsh-mobile`（dsh-base patch 随 base bundle 应用） |
| 壳层附加件 | bin/dsh.mjs（t29 runCli 修复版）、files/bundles/dsh-mobile、files/dsh-home（t33/t35/t63 行全在位）、@dsh-android/plugin-device + android-shell（t33/t35） |
| payload 文件数 | 16,601（= t64 payload 逐文件哈希比对 0 差异；engine.zip 哈希 51b747de… vs t64 588d33b7… 仅 zip 元数据差异） |

## 排除项（为什么不是 shell-final.apk）

- `repo/out/t29/shell-final.apk` 的 engine.zip = `9f50cf8a…`（16,598 条）——虽也是完整 staging 系载荷，但其 profile patch 为**空 `[]`**（t33 之前的旧版，android-device/android-shell 未插入），且早于 @dsh-android 插件进包 → 14 工具注册前提不成立。不用于 t69。

## 给 t69 冒烟的前置提醒（重要）

t65 诊断（repo/docs/t65-connection-diag.md）跑的 shell-t63.apk（engine-8c1b8e81）与 shell-t64.apk（engine-588d33b7）**载荷静态口径与 t69 相同**（api 行+包+dsh-base patch 都在）——404 的根因按 t65 §5.2 口径大概率是**运行期激活失败且引擎 stdout 走 ControlChannel 管道不进 logcat（不可见）**，不是载荷缺件。若 t69 换壳后 /api/* 仍 404：建议冒烟脚本先落壳侧 stdout 转发（或 dsh.mjs console 重定向）再定位，别再怀疑载荷组合。

## 复跑核对命令

```powershell
# APK 载荷 sha256
Get-FileHash repo\android\build\shell-t69.apk -Algorithm SHA256
# badging / 签名
aapt2 dump badging repo\android\build\shell-t69.apk
apksigner verify --print-certs repo\android\build\shell-t69.apk   # 需 JAVA_HOME=jdk21
# payload 与 t10 闭包版本比对：见本文件表格口径（node_modules/@deepseek-ai 包名+版本 diff）
```
