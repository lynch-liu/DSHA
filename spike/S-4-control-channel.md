# S-4 · 控制副通道方法表

> **状态（2026-12-23 t12 同步）**：🧾 **待执行（仅建有 evidence 模板，尚无实测证据，不预填结论）** · 前置：S-2 判 Go（socketpair 桥已通） · 执行时按本手册，并在 [`evidence/S-4/README.md`](evidence/S-4/README.md) 逐项回填。**拍板口径**：D-3＝首发内嵌 APK、D-4＝APK minSdk 31/targetSdk 36 已定，控制副通道方法表与 socketpair 设计不受影响；真机基线 Android 12+，引擎 native NDK API 26 为编译参数。D-3/D-4 拍板不等于本项已执行或已通过。

**问题**：`android/host/*` 控制副通道（能力桥之外，壳↔引擎的宿主控制面）方法表长什么样？
**Go/No-Go**：方法表定稿、桥协议版本（起始 2）落文档、双向 mock 调用全通 → Go。

## 前置

S-2 通过（socketpair 桥已通）。

## 步骤

1. **方法枚举**：壳需要引擎做的（启动/停止/状态/升级触发/探针回调）+ 引擎需要壳做的（权限申请/文件通道/通知）→ 成表。
2. **协议定稿**：消息格式（JSON over socketpair）、错误码表、`bridgeProtocol` 起始版本 = 2。
3. **mock 互通**：壳与引擎各写 mock，逐方法双向调用验证（含超时与断连语义）。
4. **安全断言**：桥只绑 socketpair（不暴露网络）；token 校验在握手层。

## 通过标准

- [ ] 方法表文档化（方法名、方向、参数、错误码）
- [ ] mock 互通全绿；断连/超时语义明确
- [ ] `bridgeProtocol=2` 写进版本矩阵（PRD §3.3）

## 证据

`spike/evidence/S-4/`：方法表文档、mock 测试记录。
