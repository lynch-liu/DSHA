# S-3 交互 P0 六项 + GPU ③④ — 真机执行结果（t28）

- 设备：OnePlus 7T Pro（d25353bb，真 arm64 / Android 11 API31 / SD855 / 4 KB 页 / SELinux Enforcing / WebView 159.0.8154.107 / Adreno 640）
- 被测：`com.dsh.s1apk`（s1apkform 引擎壳，assets/engine 首启解压，进程内 Node，WebView 加载 http://127.0.0.1:8788/ 产品 UI = DSH Web GUI「连接到此 Host」连接屏）
- 通道：adb reverse tcp:8787 → 测试表单（WiFi TCP 被 Windows 防火墙挡，curl code=000，改走 USB reverse）；结果以 state.log 原文为准
- 证据目录：`repo/spike/evidence/S-3/`（01–14 编号 + 哈希规范沿用 S 系列）

## 交互 P0 六项（acceptance-checklist.md:174 口径）

| # | 项 | 结果 | 证据 / 原文 |
|---|---|---|---|
| ① | 冷启动首屏完整可见 | PASS | `11-p0-product-firstscreen.png`：am start 后 ~3 s engine ready（logcat `s1apkform: engine ready, loading http://127.0.0.1:8788/`），产品连接屏渲染正常（暗像素 944/8500，文本密度正常，无整屏黑块）；人工目检建议补一次 |
| ② | 点击可操作控件有预期变化 | PASS | `07-p0-input-echo.png` + state.log `evt=echo&v=S3P0-echo-ok`；全屏按钮点击后页面回报 `Fullscreen is not supported`（WebView 不支持 Fullscreen API 的明确错误态，非崩溃） |
| ③ | 输入并发送测试消息 | 部分 | 输入回显 PASS（state.log echo 原文）；产品级「发送一条对话」需已连接的 agent 会话，本卡未连客户端 → 产品级发送 NOT RUN |
| ④ | 滚动/展开面板 | PASS | `08-p0-scroll.png` + state.log `winscrollY:644`（注意软键盘弹出会挡滚动，先 KEYCODE_BACK 收起再测） |
| ⑤ | 系统返回/主页再回前台不白屏不崩溃 | PASS | `12-p0-home-return.png`：KEYCODE_HOME → dumpsys ResumedActivity=launcher → am start 回前台（「current task has been brought to the front」），同 PID 14106，logcat 无 AndroidRuntime/FATAL |
| ⑥ | 登录/引导可跳过路径 | N/A | 产品首屏为 DSH Web GUI 连接屏（CDP /json title「连接到此 Host」），无登录/引导步骤，如适用项不适用 |

## GPU ③④（S-4 口径）

| # | 项 | 结果 | 证据 |
|---|---|---|---|
| ③ | 无黑块/闪屏/文字裁切/颜色异常 | PASS（像素级） | `11/05/07/08` 截图暗像素密度正常、无整屏黑块；gfxinfo 12 帧 50th=26 ms、50th gpu=3 ms；建议设备持有者人工目检补签 |
| ④ | 硬件加速生效 | PASS | `13-gpu-props.txt`：`ro.hardware.egl=adreno`、`ro.hardware.vulkan=adreno`、`ro.opengles.version=196610`(2.0)、`ro.gfx.driver.1=com.qualcomm.qti.gpudrivers.msmnile.api30`（真 Adreno 驱动，非模拟器 SwiftShader/Lavapipe）；`14-gfxinfo.txt`：gpuservice/surfaceflinger 在跑，`debug.sf.hw=0` 为开发侧属性，真机以 adreno 三连证据为准 |

## 附注（写进真机清单的坑）

- 旋转（orientation API）：`screen.orientation` 上报 `portrait-primary/portrait`，resize 监听已接线；但 `settings put system user_rotation` 被 WRITE_SETTINGS 挡（appops set 也失败，ColorOS 限制），实体旋转未测 → 真机清单标「需物理翻转或 root」。
- Fullscreen API 在 Chromium WebView 不可用（ TypeError: Fullscreen is not supported）——按「明确不支持」记录，别当崩溃。
- 软键盘弹出会遮挡滚动测试，先 BACK 收起。

## 未覆盖 / 移交

- 产品级对话发送（需连接 agent）、实体旋转目检、人工截图复核 → 设备持有者补。
- 06 内存 / 07 后台 / 08 权限不属本卡（t25 / t26 / t27 各自口径）。
