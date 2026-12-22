# Spike · M0 地基验证（时间盒 10 天）

> 依据：`docs/PRD-DSH-WebUI-Android.md` §4.4、`plan.html` M0。
> 结论规则：任一 **No-Go** → 切备选方案（WebViewAssetLoader 反代 / 降级 Compose），计划作废重写。
> 状态同步：2026-12-22（文档/QA）——只记录已有证据与明确前置，**未执行的项不写成通过**；2026-12-23 同步 EMU-1（安卓运行环境判定，构建机/native1）。

## 当前状态速览（2026-12-22）

- ✅ **S-1a 前端 dist 构建已完成**：上游 dsh 0.3.0-rc.4 的 `apps/web/dist` 已构建并通过产物/引用校验（20 个文件、4,027,494 字节），证据见 [`evidence/S-1a/build.md`](evidence/S-1a/build.md) 与 [`evidence/S-1a/dist-manifest.txt`](evidence/S-1a/dist-manifest.txt)。**S-1 的 dist 硬阻塞已解除。**
- ⏳ **S-1 主 spike（真机 WebView 兼容）尚未执行**：前置已就绪，当前阻断**仅剩真机/模拟器接入**；主链路、窄屏、Chromium 门槛、动态插件均待实测，D-4 minSdk 尚无结论。设备侧另设 **hello-addon dlopen / N-API 解析用例**（归 S-1/S-2 设备项），模板见 [`evidence/S-1/README.md`](evidence/S-1/README.md)，当前待执行、无结论。
- 🔶 **EMU-1 安卓运行环境判定（2026-12-23，native1）**：路径① x86_64 模拟器——**WHPX 实测可用**（`WHvCreatePartition` 成功；`HypervisorPresent=True`、`hypervisorlaunchtype=Auto`、WSL2 在跑；看板原「VT-x 关闭 / 无 WHPX」是假阴性），emulator 37.1.12 + `system-images;android-35;google_apis;x86_64` + AVD `dsh_x86_64` **均已就位**，唯一受阻点是 DSH 文件沙箱令 emulator 无法准备临时目录（`-accel-check` FATAL），**冷启动实测待沙箱外一次执行**（一键脚本 `powershell -NoProfile -ExecutionPolicy Bypass -File evidence/EMU-1/emu1_boot.ps1`）；路径② arm64 guest——**NoGo（宿主 AMD64，非 Windows on ARM）⇒ 本机模拟器不能直接跑 T001 的 arm64 libnode**，S-2 仍压真机；路径③ 外接/远程 adb——**当前 NoGo**（无 USB ADB 设备、/24 扫 5555 无响应）。证据与阈值见 [`evidence/EMU-1/README.md`](evidence/EMU-1/README.md)。**不写成启动通过**：`sys.boot_completed`、boot 耗时、GPU 模式均未实测。
- ✅ **T001 libnode 产物线构建机侧完成 2026-12-22**：`libnode.so`（arm64-v8a，138,701,472 字节，sha256 `0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c`）+ 92 个公有头已入 `engine/prebuilts/arm64-v8a/`（gitignore，CI 取用）；hello-addon 交叉编译通过，4 个 N-API 导入符号全部在 `libnode.so` 导出表命中（missing=0）；`engine/build-libnode.sh` 一条命令零人工步骤可复现。**边界**：构建机不能 dlopen Android arm64 ELF，addon 的设备 dlopen / 运行期验证归 S-1/S-2 设备项（见 `evidence/S-1/README.md` 模板，当前待实测）。
- 🔶 **EMU-1 已判定（见上一条 bullet 与 [`evidence/EMU-1/README.md`](evidence/EMU-1/README.md)）**：x86_64 模拟器 = 沙箱外一次冷启动即可能闭环；arm64 guest = 确定 NoGo，故 **S-2 的 arm64 运行期不由本机模拟器覆盖**（除非遗留项 O3「x86_64 镜像 ARM 翻译」实测通过）。

- 🧾 **S-2 / S-3 / S-4 / S-5 / S-6 尚未开始实测**：手册与 evidence 模板已备好（[`evidence/S-2/README.md`](evidence/S-2/README.md) … [`evidence/S-6/README.md`](evidence/S-6/README.md)），设备/产物就绪后开箱即记；当前没有任何 Go/No-Go 结论。
- 📌 **共同输入已定稿，但 D-3 仍未决**：[`engine/dist-payload-plan.md`](../engine/dist-payload-plan.md) 已定稿 v1.0（2026-12-22，commit `6e31398`，**R2 已 resolved**）：dist 由发布工作流独立 CI job `build-dsh-web-dist` 同源构建并注入引擎包、随整树 `<sha16>` 原子切换、不做 dist 单独热更、首版引擎即带 dist。该定稿对首发包内嵌（A）与首启下载（B）都成立。D-3 决策简报见 [`docs/decisions/D-3-engine-delivery.md`](../docs/decisions/D-3-engine-delivery.md)（**⏳ 待拍板**，推荐 A 为有条件建议，不是已接受决策）。

## 状态表

| 项 | 状态 | 前置 / 当前阻断 | 结论 | 证据 / 模板 |
|---|---|---|---|---|
| S-1a 前端 dist 构建 | ✅ 已完成（2026-12-22） | 无 | 通过：dist 产出并完成清单/引用校验，解除 S-1 硬阻塞 | [build.md](evidence/S-1a/build.md)、[dist-manifest.txt](evidence/S-1a/dist-manifest.txt) |
| S-1 前端×WebView（主链路） | ⏳ 未开始实测；阻断仅剩真机/模拟器 | 真机或模拟器接入（工具链与 dist 已就位）。**EMU-1 后**：模拟器侧只差沙箱外一次冷启动实测（`evidence/EMU-1/emu1_boot.ps1`）；Chromium 矩阵与国产 ROM 仍需真机 | 待实测，不预填 Go/No-Go；D-4 minSdk 待定 | [手册](S-1-frontend-webview.md)、[侦察记录](evidence/S-1-recon-0.3.0-rc.4.md)、[设备项 hello-addon 模板](evidence/S-1/README.md)、[EMU-1 判定](evidence/EMU-1/README.md) |
| S-2 bionic 起引擎 | ⏳ 未开始（evidence 模板已备） | T001 libnode 最终产物 + **arm64 设备**（EMU-1 路径② NoGo：本机 x86_64 模拟器不承载 arm64 libnode；ARM 翻译待验 O3） | —（待实测） | [手册](S-2-bionic-engine.md)、[evidence 模板](evidence/S-2/README.md)、[EMU-1 判定](evidence/EMU-1/README.md) |
| S-3 宿主行禁用清单 | 🧾 待执行（evidence 模板已备） | S-2 判 Go + 真机/模拟器 | —（待实测） | [手册](S-3-host-disable-list.md)、[evidence 模板](evidence/S-3/README.md) |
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

S-3/S-4/S-5/S-6 手册前置均为 S-2 通过（或 S-2 判 Go）；S-6 的 plan 口径另要求 debug APK、3 台不同档位设备与真实体积/内存/首屏数据。

## 设备接入后如何开箱即记

1. 先读对应手册，再打开同编号的 evidence 模板（S-2..S-6，以及 S-1 的设备项 hello-addon 用例模板）；模板把手册步骤、通过标准与原始证据槽位一一对应，并固定包含 **目的 / 环境 / 执行命令 / 原始输出 / 判定（Go-NoGo 及阈值） / 遗留问题**。
2. 把 `（待填）` 替换为实测值或实际命令；原始日志、清单、meminfo/proc 导出、截图/录屏等**原样保存到该 evidence 目录**，再在模板中引用并摘录关键行。不编造数据，不把估算或 S-1a 的参考值写成实测。
3. 未拿到实测证据前不勾选 Go/No-Go；阈值、偏差和口径冲突如实记入判定与遗留问题（S-6 有手册初版与 PRD 两套口径，交负责人校准，不自行放宽）。
4. 判定后：写 `spike/<id>-result.md`，回填本状态表，更新看板对应行并提交证据。S-6 的真实数据回填 D-3 简报的实测数据槽，**只提供数据，不代替拍板**；S-1 后定 D-4 minSdk，S-3/S-5 的清单分别落 `docs/host-disable-list.md`、`docs/deeplinks.md`。

## 执行环境要求与现状

- **设备**：Android 真机 ≥1 台（arm64-v8a 首发；Android 10–16 各一更佳）。S-5 需跨 Android 版本验证；S-6 按 plan 需 3 台不同档位设备，至少 1 台真机。**当前缺口：真机未接、模拟器待沙箱外一次实测，S-1 主 spike 与 S-2..S-6 实测因此保持未开始/待执行。**
- **模拟器（EMU-1 更新 2026-12-23）**：本机 x86_64 模拟器路线**技术上成立**——加速可用（WHPX 实测）、emulator 37.1.12 / android-35 google_apis x86_64 镜像 / AVD `dsh_x86_64` 已装齐；受阻点仅为 DSH 文件沙箱拒绝 emulator 准备临时目录。解除动作：普通 PowerShell 跑 `powershell -NoProfile -ExecutionPolicy Bypass -File spike/evidence/EMU-1/emu1_boot.ps1`。**边界**：x86_64 不覆盖 arm64 ABI（S-2）、国产 ROM 保活（S-5）、真机档位体积内存（S-6）。详见 [`docs/environment-requirements.md`](../docs/environment-requirements.md) §6 与 [`evidence/EMU-1/README.md`](evidence/EMU-1/README.md)。
- **构建机**：此前“本机无 Node/Android 工具链”的记录已过时。当前工具链已就位（JDK 21、NDK r30、Python 3.12.10、CMake 3.22.1、Node v24.22.3、pnpm 11.28.5、Android SDK platforms android-37.2 / build-tools 37 / adb 1.0.41 等，详见 [`T001-libnode-build.md`](T001-libnode-build.md) 与 [`docs/environment-requirements.md`](../docs/environment-requirements.md)）。T001 已于 2026-12-22 完成构建机侧产物线：`libnode.so`（arm64-v8a）+ 92 公有头入 `engine/prebuilts/arm64-v8a/`，hello-addon 链接期 ABI 验证通过；构建机不能 dlopen Android arm64 ELF，addon 的运行期验证归 S-1/S-2 设备项（模板 `evidence/S-1/README.md`）。
- **手册性质不变**：本目录文档是设备侧执行手册；设备与上游产物就绪后按手册执行，证据归档到 `spike/evidence/`。

## 产出

- 每项一份 `spike/<id>-result.md`（结论 + 证据链接 + 遗留问题），原始证据在本目录 `evidence/<id>/`；S-1a 已完成并归档，其余待实测。
- S-1 主 spike 结束后立即定 **D-4 minSdk**（React 19 可能把 Chromium 门槛抬到 120+）；当前未定。
- D-3 决策简报已备好（[`docs/decisions/D-3-engine-delivery.md`](../docs/decisions/D-3-engine-delivery.md)，待拍板），等待 T102/S-6 真实数据与负责人拍板，不阻塞 T101 方向性讨论。
- T001 结束后 libnode 产物入 `engine/prebuilts/`（不入 git，CI 取）。
