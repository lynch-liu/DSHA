# M2 收尾缺口清单（供队长呈交用户）

> 起草：ledger3（t4 卡，dsha-m2-finish 团队）· 2026-12-25 · 状态：**落仓版，供队长与用户裁决**（队长 2026-12-25 批准落仓；t4 草稿经队长口径确认后入仓）。
> 依据：任务看板 v26（本卡同步）、repo/docs/M2-exit-review.md（PRD §11 L649 逐条复核）、repo/docs/M1-readiness.md §11、t1 probe 卡结论（t72 定位）。

## 0. 一句话结论

M2 的 api 层「激活失败」是**虚惊**——t72 探针证明激活链主机健康，t70 报告的 /api/* 404 是冒烟脚本用 GET 打 POST-only RPC 通道的口径错误；连接层已真机 PASS。**真正剩下的 M2 缺口不在 api 层，而在能力本体（工具桩）、execHosts 组合、长会话峰值、CI runner 首跑与三项用户侧事项（U-7/U-2/交付通道）。**

## 1. api 层激活链口径修正（✅ 已解决，登记防复发）

| 项 | 状态 | 证据/入口 |
|---|---|---|
| t70 报告 REST /api/* 404 | **非缺陷**：/api 是 POST-only RPC 通道（`rpc-host.js:169-176`），GET 404 属设计行为；POST 带 cookie+client-request 信封实测 200 ok:true | `a5a94d3`、`spike/evidence/T72-LOCALIZE/` |
| api-gateway/remote-access 激活链 | **主机健康**：import OK、纤维全 ACTIVE、服务实例可取、零 FAILED 迁移；「import 错误被吞」「路由注册静默失败」两假设均证伪 | `879866e`、t72-probe 探针 + `files/dsh-home-probe/engine-probe*.log` |
| t69 连接层验收 | **accepted**：smoke-t72.ps1 两次 PASS（REST RPC ok:true + WS mux 101） | `879866e` |
| P1 修复入口 | t68 冒烟脚本 GET→POST 口径修正（`smoke.ps1` stage 1 已改）——**后续所有冒烟/CI 冒烟必须 POST 口径** | `a5a94d3` |
| P2 修复入口 | 激活可见性探针保留（`spike/tools/t72-probe/`）——组合态/激活异常留痕，防「静默失败」再被误读为「健康」 | `a5a94d3` |

## 2. t66/t71 相关（连接层解锁后的真实缺口）

- **t66（picker 端到端）✅ PASS**（`b061b56`：t32 起壳 WebView zero height 修复 + 真机复验）——t69 阻塞已解除。
- **「14 条工具真机跑通」仍不成立**：`CapabilityHub.kt:29-44` 声明 14 条 descriptor，但 `:91-100` capability/invoke 一律回 `[dev stub]`——**通道真机可用、能力本体是桩**。缺口清单：**t77 桩换真实现**（`CapabilityFileTools.kt`/`CapabilityTools.kt` 已在工作树 untracked，属他卡半成品，勿动）。
- **t71 follow-up（`39c7989`）**：execHosts 缺口是 **profile 组合问题而非 Android**——同一 dsh-mobile profile 主机 run 同样挂 17 纤维（tool-fs/tool-fs-search/skill-filesystem/agent-instructions/LocalFileReferenceService 5 家族）；api-catalog 已在 `dsh-cordis-host-runner lib/api-catalog.js:3241` 但无 host-runner 行被组合。**开 t76**（组合层补 host-runner 行）。

## 3. 真实长会话 ≥30min 峰值（t34 登记的最大缺口）

- 现状：内存三档（冷启/空闲/合成负载）已测，但**真实长会话 ≥30min 峰值未测**——t34 明确登记为最大缺口。
- 需要：设备排期 + 真实会话脚本（模型会话档此前因无设备鉴权用合成负载替代）。
- 关联：t31 内存红线 RSS≤300MB 实测超线（治理文 `t34-memory-governance.md`，v18 已拍板 A＝功能优先先接受超线，内存专项进 M2）。

## 4. CI runner 首跑

- `ci-apk-split.yml`（self-hosted Windows runner 骨架）与 `ci-lint.yml` 已落仓，但**首次真实 runner 实跑未做**（本机无 gh/auth，以首次 push 为准）。
- `docs/ci-runner-windows.md` 草稿在工作树 untracked（待归属卡收口）。
- 遗留：restat 扩展无条件 sha256 判定（t61 遗留①建议，避免增量模式级联 catch-up）。

## 5. 用户侧三项（不代拍，呈交用户）

| ID | 事项 | 现状 | 卡什么 |
|---|---|---|---|
| **U-7** | 设置页/插件面板鉴权门解除条件（/#/settings、/#/plugins 均 401，需已登录设备或有效登录令牌） | t57 如实记录「本轮无法取得视觉证据」 | S-1 真机视觉完整证据；L164 口径从「部分满足」升「满足」 |
| **U-2** | 更多设备来源（国产 ROM/Android 14+ 机型） | d25353bb（OnePlus 7T Pro/API31）在手；FR-CAP-4 后台屏需 Android 14+，本机不满足 | M2b 后台屏验收、FR-CAP-4 降级口径拍板、16KB 页加载（RD-12 需 Android 15+/新机型） |
| **交付通道（D-7）** | GitHub Releases 通道启用 | D-7 已拍板＝GitHub Releases（v18），但通道未启用 | 引擎包发布/OTA 分发源落地 |

## 6. M2 出口现状（呈交口径）

- PRD §11 L649 逐条复核：**M2 未满足**（0/11 关闭、2 partial）——条目 90「M2 收口 100%」是**卡口径收口**（四卡全收），不是 PRD 出口达标。
- D-10（`08f0ea3`）已将 M2 拆为：**M2a**（payload/tool-surface 现实化，出口 alpha-2，现有 API31 设备可全验：t77/t76/RD-12/G1/G2/G3/G6/FR-CAP-4 降级口径）/ **M2b**（Shizuku/ADB + 后台屏，出口 beta-1，Android 14+ 硬前置）。
- M2a 0 met/2 partial、M2b 0 met/0 partial（`M2-exit-review.md` §0.5）。

## 7. 建议排期（供队长与用户裁决）

1. **先做**：t77（桩换真实现）与 t76（execHosts 组合）——两者是 M2a 出口的前置，且都在现有设备可验范围。
2. **并行**：真实长会话 ≥30min 峰值测试（需设备排期，可与 t77/t76 串行共用 d25353bb）。
3. **待用户**：U-7（已登录设备/令牌）、U-2（第二台 Android 14+ 设备）、交付通道启用——三项都卡外部资源，用户拍板后即可排。
4. **收尾**：CI runner 首次 push 实跑 + restat 无条件 sha256 判定（t61 遗留①）。

---

*本清单只登记缺口与口径，不填未实测数值、不代拍决策；数值均引自已落仓证据（commit 引用见各节）。*