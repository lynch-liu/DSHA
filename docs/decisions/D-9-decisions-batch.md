# D-9 决策批次登记（内存红线 / D-5 / D-6 / D-7 / U-3 交付通道）

> 状态：✅ 已由用户拍板（2026-12-24 06:43，经队长转达登记）
> 用户原话：「①选A，②选A，③选A，④选A，⑤走 CI 重建」

## ① 内存红线 → A：功能优先，先接受超线

**决策**：M1 功能口径不阻塞；实测 RSS 480–728MB 超 PRD ≤300MB 目标的事实登记为已知口径修订，**内存专项进 M2 backlog**。

**依据**：t31 真机实测（`283f026`）机器可采项全过；超线驱动项为 Node native heap 61MB + WebView Graphics 80MB + 载荷闭包 292.6MB——真实产品载荷 + 原生渲染的正常水位（模拟器软渲曾 490MB）。PRD 目标值需按真机实测修订（修订落 PRD 由 docs 线执行，M2 内存专项卡负责治理）。

## ② D-5 android-settings（T403）→ A：进首发

**决策**：`@dshdroid/android-settings` 客户端插件进首发范围，FR-SET-4 纳入首发验收。

**代价接受**：客户端半裸包名 + React 19 构建链维护成本（R3）照单接受。T401 SettingsTabsHost 落地后按既有评估流程执行。

## ③ D-6 远端 host（SSH）/ 终端面板 → A：保留在 M4 范围

**决策**：远端 host + 终端面板不延期，继续在 M4 范围内。

**技术边界如实登记**：node-pty 原生模块真机不可加载（glibc 依赖，ERR_DLOPEN_FAILED 已复验两次）——终端功能受 Node 运行时/原生模块边界限制，M4 实现需以 JS 侧替代方案或降级路径为前提，不以原生 pty 为默认。

## ④ D-7 发布源 → A：GitHub Releases

**决策**：引擎包发布走 GitHub Releases（跟 DSH-Android 一致）。

**如实登记**：国内可达性为已知风险（R-14 厂商拦截另计）；M3 OTA 链路按此源配置。T302 前如可达性实测不达标，再按 plan §10 复评自建镜像。

## ⑤ U-3 交付通道 → CI 重建

**决策**：APK 交付走 CI 重建通道（非带外发布）。

**落地**：t27 出包工具链（engine-apk-embed.mjs + android/build.ps1）进 CI 流程；split per-abi 双包各 ~146MB（<180MB）。

## 影响面

- M1-readiness §6 决策表：D-5/D-6/D-7 由「请求」改「已拍板登记」；内存红线登记块补拍板结论
- PRD：内存预算行需按真机实测修订（落 PRD 由 docs 线执行）
- plan §10 / WBS：由 plan 维护方回写
- 看板：决策区同步
