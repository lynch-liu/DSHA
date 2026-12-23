# Spike · M0 地基验证（时间盒 10 天）

> 依据：`docs/PRD-DSH-WebUI-Android.md` §4.4、`plan.html` M0。
> 结论规则：任一 **No-Go** → 切备选方案（WebViewAssetLoader 反代 / 降级 Compose），计划作废重写。
> 状态同步：2026-12-22（文档/QA）——只记录已有证据与明确前置，**未执行的项不写成通过**；2026-12-23 同步 EMU-1（安卓运行环境判定，构建机/native1）；2026-12-23 t12 再同步 **D-3/D-4 已拍板**与第二波落仓证据（S-1 WebView 冒烟 `1637829`、EMU-17 `eb01861`、R4 探针 `1e0e26a`、T102-PREP `008f221`、t14 主机体积账为 ledger3 汇报待证据落仓）。
>
> **⚖️ 拍板与口径（用户 2026-12-23 已定，优先于下方旧快照）**：**D-3＝A，首发引擎随 APK 内嵌**（不是首启下载；后续 OTA 不变）；**D-4＝APK `minSdk = 31`（Android 12）、`targetSdk = 36`**（不是「随 S-1 结论再定」）。引擎 native 的 **NDK 目标 API 26 是编译参数**，与 APK minSdk 31 分立；T001/T001-X64 产物不作废、不重编，也不代表已在 Android 12+ 真机运行验证。S-1 只用于内核兼容矩阵与降级行为取证。本页下方带日期的旧句子保留为历史；与本节冲突的，以本节与 [PRD §4.6](../docs/PRD-DSH-WebUI-Android.md)、[D-3 记录](../docs/decisions/D-3-engine-delivery.md) 为准。**真机 arm64 仍是硬缺口 R4，以下快捷结论不是任何真机 Go。**

## 当前状态速览（2026-12-23 t12 同步；带日期旧句为历史）

- ✅ **S-1a 前端 dist 构建已完成**：上游 dsh 0.3.0-rc.4 的 `apps/web/dist` 已构建并通过产物/引用校验（20 个文件、4,027,494 字节），证据见 [`evidence/S-1a/build.md`](evidence/S-1a/build.md) 与 [`evidence/S-1a/dist-manifest.txt`](evidence/S-1a/dist-manifest.txt)。**S-1 的 dist 硬阻塞已解除。**
- **S-1 主 spike（真机 WebView 兼容）＝未判定（Host 阻塞，非 WebView No-Go；t6，commit `1637829`）**：静态 dist 裸部署按设计缺 Host 注入的 `window.__ModuleLoader__` bootstrap facade，只渲染错误边界；自构建官方源码 Host 起后 WebView 能注入 boot、执行模块、WS 101 收帧，但 Host `24 entries` / 前端 `4 required entries` 未激活，停在 `Failed to load plugins`，产品 UI 从未挂载，故无 Go、也不能判 No-Go。窄屏三档仅错误边界页可判（无横向溢出），产品触控目标/遮挡不可判；WebView 仅 **124.0.6367.219** 一点，不能推兼容达标/不达标。**D-4 已由用户拍板（见顶部），不再等 S-1 定；S-1 仅供内核兼容矩阵/降级行为取证。** 解除前置是完整 DSH Host 跑进模拟器/真实产品首屏（t19），不是 WebView 能力或设备。详见 [`evidence/S-1/webview-smoke/README.md`](evidence/S-1/webview-smoke/README.md)。
- ✅ **EMU-1 已闭合（t1，commit `ad8fc42`；功能口径 Go，性能口径不成立）**：WHPX 实测可用；emulator 37.1.12 + `android-35;google_apis;x86_64` 的 AVD 冷启动至 `sys.boot_completed=1` 实测 **+69s**，adb 在线；实际 GPU 为 **SwiftShader／lavapipe 软件渲染**，不可用于性能结论。x86_64 guest 不能承载 T001 的 arm64 `libnode.so`（ARM 翻译未验证）；无真机/外接 adb。证据 [`evidence/EMU-1/README.md`](evidence/EMU-1/README.md)、[`evidence/EMU-17/`](evidence/EMU-17/)。
- ✅ **T001 libnode 产物线构建机侧完成 2026-12-22**：`libnode.so`（arm64-v8a，138,701,472 字节，sha256 `0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c`）+ 92 个公有头已入 `engine/prebuilts/arm64-v8a/`（gitignore，CI 取用）；hello-addon 交叉编译通过，4 个 N-API 导入符号全部在 `libnode.so` 导出表命中（missing=0）；`engine/build-libnode.sh` 一条命令零人工步骤可复现。**边界**：构建机不能 dlopen Android arm64 ELF，addon 的设备 dlopen / 运行期验证归 S-1/S-2 设备项（见 `evidence/S-1/README.md` 模板，当前待实测）。
- **第二波其他实证（2026-12-23）**：R4 探针（t5，commit `1e0e26a`）在模拟器 x86_64 翻译层以 uid=2000 shell 域跑通真 libnode.so 与重编 N-API 插件，判 **B 部分可用**——只是功能探针，不是应用进程/完整引擎，不关 R4、不代替真机；同时暴露 T001 libnode 缺 `DT_NEEDED liblog.so`、T001 hello-addon.so 未链 libnode 两缺陷。**T001-L（t9）修复未落仓**：当前没有经修复/重出哈希的产物，不得写成已完成。T102-PREP 仅脚本干跑夹具（`engine.zip` 511,321 B，合成 payload，非真实引擎包/非成品 APK）；t14 首批主机实测（ledger3 任务汇报，尚未见独立证据落仓）：arm64 libnode 原件 138,701,472 B、strip 后 112,195,712 B，双 ABI 均 strip 已 224,391,424 B（>220MB 触发线，尚未含 dist/引擎 JS/壳；**主机实测、非成品 APK**）。是否仅内嵌 arm64 为 **U-1 待用户确认**，队长建议首发仅 arm64、x86_64 只作开发/CI；不代拍板。详见 [`docs/M1-readiness.md`](../docs/M1-readiness.md)。

- 🧾 **S-2 / S-3 / S-4 / S-5 / S-6 尚无正式 Go/No-Go 结论**：手册与 evidence 模板已备好（[`evidence/S-2/README.md`](evidence/S-2/README.md) … [`evidence/S-6/README.md`](evidence/S-6/README.md)）。S-2 目前只有模拟器翻译层 shell 域的功能探针（t5，`1e0e26a`）与构建机静态输入，不是应用进程/完整引擎运行期结果，不代替设备；S-3-PREP 主机静态 35/35 仅是前置；S-2 设备运行期、S-3 真机进程/kill/端口/fd/SIGPIPE、S-4/S-5/S-6 均待真机或可测成品；设备到来按 [`docs/RUNBOOK-device.md`](../docs/RUNBOOK-device.md) 执行，不预填判定。
- 📌 **共同输入与 D-3 均已定稿/拍板**：[`engine/dist-payload-plan.md`](../engine/dist-payload-plan.md) 已定稿 v1.0（2026-12-22，commit `6e31398`，**R2 resolved**）：dist 同源构建注入、随整树 `<sha16>` 原子切换、不单独热更、首版即带 dist。D-3 已由用户 2026-12-23 拍板 **A 首发内嵌 APK**；D-4 已定 **minSdk 31 / targetSdk 36**，见 [`docs/decisions/D-3-engine-delivery.md`](../docs/decisions/D-3-engine-delivery.md) §7 与 [PRD §4.6](../docs/PRD-DSH-WebUI-Android.md)。下文历史段中「D-3 待定 / 两变体都备测 / 等 S-1 定 D-4」的文字保留为当时计划，不再作为开工前置。

## 状态表

| 项 | 状态 | 前置 / 当前阻断 | 结论 | 证据 / 模板 |
|---|---|---|---|---|
| S-1a 前端 dist 构建 | ✅ 已完成（2026-12-22） | 无 | 通过：dist 产出并完成清单/引用校验，解除 S-1 硬阻塞 | [build.md](evidence/S-1a/build.md)、[dist-manifest.txt](evidence/S-1a/dist-manifest.txt) |
| S-1 前端×WebView（主链路） | 🟡 未判定：Host 阻塞，非 WebView No-Go（t6 `1637829`）；仅模拟器 WebView 124.0.6367.219 样本 | 缺完整 DSH Host 进模拟器/真实产品首屏（t19）；Chromium 矩阵与国产 ROM 仍需真机；**D-4 已拍板**但兼容矩阵未测 | 无正式 Go/No-Go；仅错误边界页可判无横向溢出，产品 UI/触控不可判；不能写兼容达标/不达标 | [手册](S-1-frontend-webview.md)、[t6 证据](evidence/S-1/webview-smoke/README.md)、[侦察](evidence/S-1-recon-0.3.0-rc.4.md)、[EMU-1](evidence/EMU-1/README.md) |
| S-2 bionic 起引擎 | 🟡 仅主机侧代理验证；设备运行期待真机 | 需 arm64 **真机**（R4；本机 x86_64 模拟器不承载 arm64 libnode，翻译未验）；主机侧 `docs/RUNBOOK-device.md` 备好 | 无真机 Go/No-Go；主机侧替代不作设备结论 | [手册](S-2-bionic-engine.md)、[evidence 模板](evidence/S-2/README.md)、[RUNBOOK](../docs/RUNBOOK-device.md) |
| S-3 宿主行禁用清单 | 🧾 真机待执行；主机静态前置 35/35（S-3-PREP/T101-PREP） | S-2 设备 Go + 真机 | 无真机结论；静态≠实测 | [手册](S-3-host-disable-list.md)、[evidence 模板](evidence/S-3/README.md)、[PREP](evidence/S-3-prep/README.md) |
| S-4 控制副通道方法表 | 🧾 待执行（evidence 模板已备） | S-2 判 Go（socketpair 桥已通）+ 真机/模拟器 | —（待实测） | [手册](S-4-control-channel.md)、[evidence 模板](evidence/S-4/README.md) |
| S-5 权限深链 | 🧾 待执行（evidence 模板已备） | S-2 判 Go + 真机/模拟器（跨 Android 10/12/14/16 需对应设备） | —（待实测） | [手册](S-5-permissions-deeplinks.md)、[evidence 模板](evidence/S-5/README.md) |
| S-6 体积内存 | 🧾 待执行（evidence 模板已备） | S-2 判 Go + 可测壳 APK/引擎包（T102 等）+ 真机（plan：3 台不同档位） | —（待实测；阈值口径见手册与模板） | [手册](S-6-size-memory.md)、[evidence 模板](evidence/S-6/README.md) |
| T001 libnode 产物线 | ✅ 构建机侧完成（2026-12-22）：libnode.so（arm64-v8a，138.7 MB）+ 92 公有头入 `engine/prebuilts/arm64-v8a/`；hello-addon 交叉编译通过、4 个 N-API 导入符号全部命中 libnode.so 导出表（missing=0）；`engine/build-libnode.sh` 零人工步骤可复现 | —（关键路径第一块硬骨；设备 dlopen 归 S-1/S-2） | 构建机侧通过：产物 + 静态/链接期 ABI 验证（ELF AArch64、SONAME、`napi_register_module_v1` 导出）；设备 dlopen/运行期未做，不写成 Go | [手册](T001-libnode-build.md)、[过程记录](evidence/T001/README.md)；运行时补测见 [S-1 设备用例模板](evidence/S-1/README.md) |

> 同步口径：S-1 分两层——**S-1a（构建 dist）已完成**，**S-1 主 spike（真机 WebView 兼容）未完成**；不要把 S-1a 的产物证据当作 S-1 的 Go 结论。hello-addon 设备 dlopen / N-API 解析用例在 `evidence/S-1/README.md` 单独记录，当前待执行；它也不等于 T001 已完成或 S-1 主链路 Go。S-2..S-6 均为“未开始/待执行”，只建了 evidence 模板，不含任何实测数据。

## 开工顺序（并行）

```text
S-1a 前端 dist 构建            ✅ 已完成（evidence/S-1a/）
S-1 主链路（真机 WebView）       ⏳ 等真机/模拟器接入（EMU-1：模拟器只差沙箱外一次冷启动实测）
  └─ 设备项 hello-addon dlopen/N-API 解析用例（模板 evidence/S-1/，待实测）
S-2 bionic 起引擎               ⏳ 等 T001 最终产物 + arm64 真机/模拟器（本机模拟器是 x86_64，EMU-1 路径② NoGo）
  └─ 判 Go 后：S-3 / S-4 / S-5 / S-6 跟进（S-6 另需可测 APK/engine.zip）
T001 libnode 产物线             ✅ 构建机侧完成（产物入 engine/prebuilts/arm64-v8a/；设备 dlopen 归 S-1/S-2）
```

S-3/S-4/S-5/S-6 手册前置均为 S-2 通过（或 S-2 判 Go）；S-6 的 plan 口径另要求 debug APK、3 台不同档位设备与真实体积/内存/首屏数据。**t12 当前补充**：设备运行期统一从 [`docs/RUNBOOK-device.md`](../docs/RUNBOOK-device.md) 接手；D-3/D-4 已拍板，S-6 仅按已选首发内嵌 A 备测，保留瘦包/OTA 数据作对照或发布门禁调查，不把两变体都当待决发布候选。

## 设备接入后如何开箱即记

1. 先读对应手册，再打开同编号的 evidence 模板（S-2..S-6，以及 S-1 的设备项 hello-addon 用例模板）；模板把手册步骤、通过标准与原始证据槽位一一对应，并固定包含 **目的 / 环境 / 执行命令 / 原始输出 / 判定（Go-NoGo 及阈值） / 遗留问题**。
2. 把 `（待填）` 替换为实测值或实际命令；原始日志、清单、meminfo/proc 导出、截图/录屏等**原样保存到该 evidence 目录**，再在模板中引用并摘录关键行。不编造数据，不把估算或 S-1a 的参考值写成实测。
3. 未拿到实测证据前不勾选 Go/No-Go；阈值、偏差和口径冲突如实记入判定与遗留问题（S-6 有手册初版与 PRD 两套口径，交负责人校准，不自行放宽）。
4. 判定后：写 `spike/<id>-result.md`，回填本状态表，更新看板对应行并提交证据。S-6 的真实数据用于验证 D-3 A 的体积/内存预算与 U-1 决策复核（**不改变已拍板的 D-3/D-4，也不代替用户定 U-1**）；S-1 只补内核兼容矩阵/降级行为，不再等待 S-1 定 minSdk；S-3/S-5 的清单分别落 `docs/host-disable-list.md`、`docs/deeplinks.md`。

## 执行环境要求与现状

- **设备**：Android 真机 ≥1 台 arm64-v8a（**当前硬缺口 R4：真机未接**）。APK 基线已定 minSdk 31（Android 12），验收目标覆盖 Android 12–16；模拟器只能做部分替代。S-5 权限回跳跨 Android 版本（12/14/16；更早版本不在壳支持范围）需对应设备/模拟器；S-6 按 plan 需 3 台不同档位设备，至少 1 台真机。设备到手按 [`docs/RUNBOOK-device.md`](../docs/RUNBOOK-device.md) 开跑。
- **模拟器（EMU-1 已闭合，commit `ad8fc42`）**：x86_64 Android 15（API 35）AVD `dsh_x86_64` 已实测冷启动 +69s 至 boot_completed=1、adb 在线，WHPX 可用；GPU 实际 SwiftShader 软件渲染，不作性能口径。该模拟器可承载 WebView/Host 侧旁证（S-1 t6 已用）；**x86_64 不覆盖 arm64 ABI 设备运行期（S-2）、国产 ROM 保活（S-5）、真机档位体积内存（S-6）**；是否给 x86_64 发布 ABI 是待确认 U-1，不等同模拟器可跑。详见 [`evidence/EMU-1/README.md`](evidence/EMU-1/README.md)。
- **构建机**：此前“本机无 Node/Android 工具链”的记录已过时。当前工具链已就位（JDK 21、NDK r30、Python 3.12.10、CMake 3.22.1、Node v24.22.3、pnpm 11.28.5、Android SDK platforms android-37.2 / build-tools 37 / adb 1.0.41 等，详见 [`T001-libnode-build.md`](T001-libnode-build.md) 与 [`docs/environment-requirements.md`](../docs/environment-requirements.md)）。T001 已于 2026-12-22 完成构建机侧产物线：`libnode.so`（arm64-v8a）+ 92 公有头入 `engine/prebuilts/arm64-v8a/`，hello-addon 链接期 ABI 验证通过；构建机不能 dlopen Android arm64 ELF，addon 的运行期验证归 S-1/S-2 设备项（模板 `evidence/S-1/README.md`）。
- **手册性质不变**：本目录文档是设备侧执行手册；设备与上游产物就绪后按手册执行，证据归档到 `spike/evidence/`。

## 产出

- 每项一份 `spike/<id>-result.md`（结论 + 证据链接 + 遗留问题），原始证据在本目录 `evidence/<id>/`；S-1a 已完成并归档，其余待实测。
- **D-4 已由用户 2026-12-23 拍板：APK minSdk 31 / targetSdk 36**；S-1 后续补的是内核 120 门槛与降级行为的兼容矩阵证据，可能触发降级页/兼容测试/内核分发策略，不自动改 minSdk；引擎 native 的 NDK API 26 是编译参数，不重编。拍板全文与边界见 [PRD §4.6](../docs/PRD-DSH-WebUI-Android.md) 与 [决策记录 §7](../docs/decisions/D-3-engine-delivery.md)。
- **D-3 已由用户 2026-12-23 拍板：A，首发内嵌 APK**（[`docs/decisions/D-3-engine-delivery.md`](../docs/decisions/D-3-engine-delivery.md) §7）；T102/S-6 真实数据用于验证已选路线和执行门禁，不是重新等 D-3 拍板。T102-PREP 仅脚本干跑，真实 `engine.zip` 与成品 APK 体积/内存仍无实测。
- T001 结束后 libnode 产物入 `engine/prebuilts/`（不入 git，CI 取）。
