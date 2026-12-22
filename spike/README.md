# Spike · M0 地基验证（时间盒 10 天）

> 依据：`docs/PRD-DSH-WebUI-Android.md` §4.4、`plan.html` M0。
> 结论规则：任一 **No-Go** → 切备选方案（WebViewAssetLoader 反代 / 降级 Compose），计划作废重写。

## 开工顺序（并行）

```
S-1 前端×WebView 兼容   ┐
S-2 bionic 起引擎      ├─ 并行；S-2 依赖 T001 先出第一个产物
T001 libnode 产物线     ┘  （关键路径第一块硬骨，M0 就启动）
```

S-3/S-4/S-5/S-6 在 S-1/S-2 拿到初步结果后串行跟进。

## 状态表

| 项 | 状态 | 负责人 | 结论 | 证据 |
|---|---|---|---|---|
| S-1 前端×WebView | 侦察中（dist 构建是硬阻塞） | | | evidence/S-1-recon-0.3.0-rc.4.md |
| S-2 bionic 起引擎 | 未开始（依赖 T001） | | | |
| S-3 宿主行禁用清单 | 未开始（依赖 S-2） | | | |
| S-4 控制副通道方法表 | 未开始（依赖 S-2） | | | |
| S-5 权限深链 | 未开始（依赖 S-2） | | | |
| S-6 体积内存 | 未开始（依赖 S-2） | | | |
| T001 libnode 产物线 | 未开始 | | | |

## 执行环境要求

- Android 真机 ≥1 台（Android 10–16 各一更佳）、Android SDK + NDK、JDK 17+、Node ≥24.22.3（构建机）
- 本机（Windows 工作区）无 Node/Android 工具链 → 本目录文档为**执行手册**，在具备工具链的机器上运行；证据归档到 `spike/evidence/`

## 产出

- 每项一份 `spike/<id>-result.md`（结论 + 证据链接 + 遗留问题）
- S-1 结束后立即定 **D-4 minSdk**（React 19 可能把 Chromium 门槛抬到 120+）
- T001 结束后 libnode 产物入 `engine/prebuilts/`（不入 git，CI 取）
