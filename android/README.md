# android/ · Kotlin 壳（M1 起填充）

WebView 宿主 + CapabilityHub + TriggerHub + EngineManager。

M0 阶段不写 UI（Spike 优先）。S-1/S-2 拿到 Go 后按开发计划 M1 开工：
T101 能力桥 → T103 WebView 壳 → T104/T105 权限页/引导 → T107 崩溃恢复 → 拆 webOnly 门禁。

## 已拍板的构建基线（2026-12-23，用户决定；本目录尚无实现）

| 项 | 口径 | 落地状态 |
|---|---|---|
| 壳 APK 平台（D-4） | `defaultConfig.minSdk = 31`（Android 12）、`targetSdk = 36`；目标系统/兼容矩阵 Android 12–16（API 31–36）。WebView ≥120 的目标仍在，但系统 API ≥31 不保证内核 ≥120，低内核只读降级提示保留 | **未落代码**：目前只有本说明，无 Gradle 工程、`build.gradle.kts`、壳 APK；真机/模拟器验证未做 |
| 引擎 native（与 D-4 分立） | `libnode.so` 等按 NDK 目标 **API 26** 编译（`engine/build-libnode.sh` 默认 `ANDROID_API=26`）；它是 native 编译参数，不是 APK 的 `minSdk`。T001/T001-X64 产物不作废、不因 D-4 重编；在 API 31+ 上可运行属平台常规预期，真机未验证（R4） | 仅构建机交叉编译/静态证据；运行期待真机 |
| 引擎交付（D-3） | 首发引擎随 APK 内嵌：出厂 `engine.zip` 放 APK `assets`，首次启动校验/解压出厂包、整树原子切换、`.installed` 最后写、探针失败不切 `current`；**首启没有联网下载引擎阶段**。M3 OTA 升级/回滚不变；不要另造第二份可由壳热更的 dist | **未实现**：T102 正式出包、T103 首次装载/EngineManager、T110 引导均未开工；T102-PREP 仅为脚本干跑 |
| 首发 ABI（U-1） | **待用户确认**：队长建议仅内嵌 arm64、x86_64 只作开发/CI（t14 主机实测双 ABI 均 strip 已超 220 MB 触发线，非成品 APK）；`x86_64` 不自动进首发包 | 不代拍板 |

> **运行期探针与 T107 传输输入（2026-12-23）**：`spike/evidence/R4-RUNNER/A-runner.md` 仅记录 t17 在既有 `emulator-5554` 上以实验 runner + 旧 baseline `libnode.so` + 临时 shim 得到的三档冒烟，不是本目录的壳实现，不填任何真机/性能/去 shim 结论。T107 的 APK 内 WebView 传输规范草案（选本机回环动态端口真实 HTTP，不用 `file:///android_asset/`、`content://` 或生产 `adb reverse`；明文只窄豁免 `127.0.0.1`）见 `spike/evidence/R4-RUNNER/TRANSPORT.md`，标 `[待 M1 实测]` 的条目仍未通过验收。

上线前安全与体积约束以 [PRD §4.6](../docs/PRD-DSH-WebUI-Android.md)、[D-3 决策记录](../docs/decisions/D-3-engine-delivery.md) 与 [SECURITY](../docs/SECURITY.md) 为准；明文回环、权限、原生插件 `-lnode` 等实现项不因上述口径同步而视为已完成。
