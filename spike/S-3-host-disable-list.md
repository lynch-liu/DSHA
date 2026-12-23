# S-3 · 宿主行禁用清单

> **状态（2026-12-23 同步）**：🧾 **待执行（真机实测仍未开始）** · 前置：S-2 判 Go（引擎能裸跑上游 0.3.0-rc.4） · 设备就绪后按本手册执行，并在 [`evidence/S-3/README.md`](evidence/S-3/README.md) 逐项回填。
>
> ⚠️ 2026-12-23 进展口径：本轮仅完成了**设备无关的静态推导**（宿主禁用候选行 + `文件:行` 机制证据，见 [`evidence/S-3-prep/README.md`](evidence/S-3-prep/README.md)）。推导≠实测：本手册「通过标准」三条**全部未勾**，任何行「在安卓上确实报错/确实被禁且引擎正常启动」仍以真机 `--dump-config` + 启动日志为准。
>
> 🧪 2026-12-23 T101-PREP：推导已落位为 bundle 草案（[`files/bundles/dsh-mobile/`](../files/bundles/dsh-mobile/) + [`files/dsh-home/profiles/dsh-mobile/`](../files/dsh-home/)），并通过**主机侧** `dsh --profile dsh-mobile --dump-config` 验证 35 目标行组合终态（证据与真机复核清单见 [`evidence/T101-prep/README.md`](evidence/T101-prep/README.md)）。仍属主机静态组合验证，本手册实测口径不变。
>
> 📱 t12 口径：真机运行期按 [`docs/RUNBOOK-device.md`](../docs/RUNBOOK-device.md) §3 只补 PREP 不能证明的项（真实进程树/`kill -9` 重启、端口占用、fd 泄漏、SIGPIPE）；实机基线 Android 12+（D-4 APK minSdk 31，已拍板；NDK API 26 是引擎编译参数，不改本实测口径）。D-3/D-4 拍板不改变 S-3 待真机的事实。

**问题**：dsh-official-bundles / profile 里哪些插件行假设桌面宿主（pty、sqlite native、sharp native 等），在手机上必须禁用？
**Go/No-Go**：清单可枚举、禁用后引擎正常启动、每个被拦插件有语义化错误码 → Go。

## 前置

S-2 通过（引擎裸跑上游 0.3.0-rc.4）。

## 步骤

1. **枚举**：在 profile 里全量启用 bundle，逐个启动记录崩溃/告警 → 产出候选禁用清单。
2. **分类**：
   - 桌面专属（pty 终端、桌面文件、Computer Use macOS/Windows）→ `disabled` + 错误码（如 `HOST-UNSUPPORTED`）
   - 可用但需适配（sharp → wasm 补丁 09 已 covers）→ `patched`
   - 手机可用 → 保持启用
3. **错误语义化**：被拦插件的调用方（Web 前端）拿到可读错误而非白屏。
4. **回归**：禁用清单落进 profile 模板后，S-2 全流程复跑。

## 通过标准

- [ ] 禁用清单成表（插件名 → 原因 → 错误码 → 补丁/适配状态）
- [ ] 引擎带清单启动正常；pty/sqlite/sharp 三类宿主行各有结论
- [ ] 清单写入 `docs/host-disable-list.md`（M1 T103 的输入）

## 证据

`spike/evidence/S-3/`：逐插件启动日志、禁用清单初稿。
