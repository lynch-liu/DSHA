# 03 · WebView 内核与交互 — result

**状态：内核 PASS（系统 WebView 口径）；交互 P0 待人工**

- 系统当前 WebView：`com.google.android.webview` 159.0.8154.107，major 159 ≥120 → 满足全功能基线（T8）；真机样本，与模拟器样本（API35→124.0.6367.219、API37.2→149.0.7827.5）分开记，不混填。
- WebView devtools socket：`/proc/net/unix` 无 `webview_devtools_remote` 条目（本测试构建 WebView 不可调试）→ 页内 Chromium 自证 **NOT AVAILABLE**，不伪造；如需内核自证需可调试构建。
- 交互 P0 六项（首屏完整/点击/输入发送/滚动/返回回前台/引导跳过）：**NOT RUN**（需人工在真机完成并录屏；Launch 截图 cold-*.png 只证明启动不白屏，不构成交互通过）。
- 降级路径：主版本 159 ≥120，降级分支不适用本机。

**证据**：`20261223T131700Z/03-webview-sockets.txt`（空，原样）；`../01-device-baseline/20261223T131400Z/06-dumpsys-webviewupdate.txt`；`../05-startup-latency/20261223T131600Z/screens/*.png`。

## t28 真机补记（2026-12-23，OnePlus 7T Pro / com.dsh.s1apk）

- **devtools 更正**：s1apkform 构建的 WebView **可调试**——`/proc/net/unix` 有 `webview_devtools_remote_<pid>`，`adb forward tcp:9222` 后 CDP `/json/version` 返回 Chrome/159.0.8154.107。上文「本测试构建 WebView 不可调试」不适用于 s1apkform 构建（那是 t25 另一构建的口径），以本条为准。
- **交互 P0 六项真机执行**：①冷启首屏 PASS ②点击 PASS ③输入回显 PASS/产品级发送 NOT RUN ④滚动 PASS ⑤HOME/回前台 PASS ⑥不适用。证据与逐条原文：`repo/spike/evidence/S-3/15-p0-interaction-result.md`（01–14 编号）。
- **GPU ③④**：真 Adreno（`ro.hardware.egl/vulkan=adreno`、`ro.gfx.driver.1=com.qualcomm.qti.gpudrivers.msmnile.api30`），gfxinfo 50th gpu=3 ms，截图无黑块 → PASS（人工目检建议补签）。证据 `S-3/13-gpu-props.txt`、`14-gfxinfo.txt`。
