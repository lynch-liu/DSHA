# DSHA 任务看板（KANBAN）

> 更新时间：2026-12-24 17:31 · 维护人：lead · 多 agent 并行开发唯一事实源
> 设备：d25353bb（arm64 模拟器）· 引擎端口 37835 · payload sha `8c1b8e8177811687`
> v26：D-8 项目名统一为 DSHA（commit 56898ee）；引擎 profile 名 `dsh-mobile` 为技术标识符保留

## 一、当前进展

### M0（收口）— ✅ 完成
- 开发桥真 Host 判定 Go（t19/S-1）；原生模块 arm64 翻译层缺口明确（node-pty/sharp ERR_DLOPEN_FAILED，node:sqlite 可用）
- 权限行激活修复（t63）：`cordis.patch.yml` 改扁平 id-addressed 条目（applyPatches 语义核实：`- patch:` 包裹格式无效，非插入条目按 id 整体替换 target）
- shell-t63.apk（213,169,209 B）装真机验证：权限错误消失，SPA 完整挂载（标题/侧栏/hero/composer 全在）

### 真机验证发现的新缺口（t63，2026-12-24）
| # | 缺口 | 根因（t65 已定位） | 状态 |
|---|------|------|--------|
| G1 | 设备引擎 `/api/*` REST 全 404（带 token 后 401 → 会话 cookie 后 404） | **载荷级**：R4-RUNNER 载荷组合面只挂 SPA 静态层，api-gateway 无路由；认证层正常、路由层缺失，非 patch 问题 | 🔴 待换载荷验收 |
| G2 | WS mux `/api/remote.mux` 不可达 | 同 G1（数据层未挂载） | 🔴 待换载荷验收 |
| G3 | 工作区选择器点击无反应 | 同 G1/G2 的下游表现（picker 自身无缺陷；backend browse 已通告、DOM 在位） | 🟠 随 G1 一并验收 |
| G4 | ~~MainActivity.kt:163 CSP 引号 bug~~ ✅ t64 修复（directive/meta 分离 + 响应头只放 directive 值） | 真机 console error=0 | ✅ 已验证 |
| G5 | ~~WebView localStorage=null（opaque origin）~~ ✅ t67 修复（domStorageEnabled=true） | localStorageType=object、rehydration 错误清零 | ✅ 已验证 |

**t65 关键证据**：profile patch 行格式正确、android-device/android-shell 均激活（logcat 实证 14 工具注册）；`node-runner.sh` 头注自述 "proof-of-capability payload only, NOT a shipping payload"。与 t63 不同族（t63 是行格式 bug，已修）。

### 已验证可用
- SPA 首屏（软渲 WebView149/411x914）、console error=0（除 G4/G5 的 CSP/storage 噪音）、引擎 RSS ~262MB、domContentLoaded ~12.6s

## 二、接下来的开发计划

```
M1 收尾（当前）        M2 并行面（就绪后展开）
├─ t64 ✅ CSP 引号修复  ├─ t69 连接层验收换 T101/T102 完整载荷
├─ t65 ✅ 连接层诊断    ├─ t66 选择器 E2E（在新载荷上）
├─ t67 ✅ opaque-origin ├─ localStorage/snapshot（G5 ✅）
└─ shell-t64.apk 待集成 └─ M2 特性（preset/composer 深链…）
```

关键判断（t65 已证伪旧假设）：G1/G2 **不是** patch 行未激活（profile 行格式正确、android-device/android-shell 激活实证 14 工具注册）。根因是**载荷级**——R4-RUNNER 载荷自述 proof-of-capability only，组合面不含 api-gateway/remote-access 数据层。修复动作 = **连接层验收换到 T101/T102 完整组合载荷**，无需改 patch。

## 三、任务看板（可并行）

| 任务 | 写域（互斥） | 依赖 | 验收 |
|------|------------|------|------|
| t64 ✅ CSP 引号修复 | `repo/android/src/com/dsh/shell/MainActivity.kt` | 无 | console 无 CSP meta 错误 ✅ |
| t65 ✅ 连接层诊断 | 只读；产出 `repo/docs/t65-connection-diag.md` | 无 | 根因定位：载荷级非 patch 级 ✅ |
| t67 ✅ opaque-origin storage | `repo/android/src/com/dsh/shell/` | 无 | localStorage 非 null ✅ |
| t69 连接层验收换载荷 | 设备验证（T101/T102 完整组合载荷出包 + REST/WS/picker 冒烟） | t65 结论 | `/api/session/list` 等 200；WS mux 握手；picker 端到端 |
| t66 选择器 E2E | 设备验证脚本 | t69 | 点击添加工作区 → browse picker → 选目录 → composer 激活 |
| docs v6 快照 | `repo/docs/`（M1-readiness 增量） | t69 | 看板与仓一致 |

并行规则：写域互斥；设备验证串行（同一模拟器单写者）；诊断与修复分离（t65 只读不写）。

## 四、风险与口径

- **16KB 页边界**：PAGESIZE=4096 是 x86_64 宿主页口径，arm64 真机 16KB 加载未测（RD-12），不得读作已了结
- **t19 证据口径**：S-1 的 API 200 全部来自 host 引擎（开发桥），设备引擎 API 面是未验证区（本看板 G1/G2 即此区结果）
- **复跑口径**：t19 的 run-capture.ps1 出包后 HostUrl 换设备内 `:engine` 端口即闭合 APK 形态判定（已记入 t10 集成验收）
- **端口/token 轮换**：设备引擎每次启动 `--port 0` 随机端口、token 随之轮换——复测必须从**当次 logcat 的 entryUrl** 取端口与 token（t65 实测：沿用旧端口得到 connection refused）
- **引擎 stdout 可见性**：引擎 stdout 走 ControlChannel 管道不进 logcat；查 api-gateway 挂载错误需壳侧日志转发（t65 §5.2）
