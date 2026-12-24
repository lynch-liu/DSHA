# t70 壳侧 stdout 转发（native2，2026-12-24）

任务：t69 冒烟 FAIL 归因修正后（载荷完整、运行期激活失败不可见）的定位前置——引擎 stdout tee 到 logcat + dsh-home 日志文件。

## 改动（最小化，未动 ControlChannel 协议解析）

1. `repo/android/src/com/dsh/shell/ControlChannel.kt`
   - 新增 `setTeeLogFile(file: File?)`（object 级 @Volatile 属性）：打开 `dsh-home/engine-stdout.log` 追加写（UTF-8，parent mkdirs）。
   - 读循环内每行（去首尾空白后、非空）：原有 `Log.i(TAG, "control: $text")` 保留不动；新增 `Log.i("DSH-ENGINE", text)`（tag DSH-ENGINE，INFO 全量——含 JSON 通知行与引擎裸 stdout/stderr 行，native 侧 stderr 已 dup2 进同一管道）+ `tee(text)` 落文件并 flush（写失败吞异常，不影响控制通道）。
2. `repo/android/src/com/dsh/shell/EngineService.kt`
   - `ControlChannel.start` 之前一行：`ControlChannel.setTeeLogFile(File(filesDir, "dsh-home/engine-stdout.log"))`。

协议解析（android/host/listen JSON、"dsh web:" 兜底）零改动。

## 出包

- 命令：`powershell -File repo/android/build.ps1 -CompletePayload -Out shell-t70.apk`
- 产物：`repo/android/build/shell-t70.apk`，**sha256 `60D3E908C7F6ACB4873EBAC38EC3C59D77986C9A8006F9DA662E05B8C3AE6271`**，213,169,209 B
- payload：16,601 文件，payload sha256 `70ed07beb9e3e38426fe74b2e31a2744b149e53aabb141bbd51c32bb68b1074c`（t35 先删后拷覆盖修复在位）
- 签名：apksigner verify V3.0（CN=DSH Dev，与 t64/t69 同 keystore）
- dex 实证：`DSH-ENGINE` / `engine-stdout.log` / `setTeeLogFile` 字符串均在

## 冒烟口径（给 agent-16）

装机后 `adb logcat | grep DSH-ENGINE` 即见引擎全量 stdout（含 api-gateway/remote-access 激活错误行）；文件在 `/data/data/com.dsh.shell/files/dsh-home/engine-stdout.log`（run-as cat 可读）。

## 未验证项（如实）

- 未装机（真机 d25353bb 归 agent-16）——tee 行为待 t70 冒烟实证；logcat 可见性以冒烟为准。
- APK 不入库；代码改动未 commit，交队长集成。
