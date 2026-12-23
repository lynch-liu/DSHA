# 03 · WebView 内核与交互 — result

**状态：内核 PASS（系统 WebView 口径）；交互 P0 待人工**

- 系统当前 WebView：`com.google.android.webview` 159.0.8154.107，major 159 ≥120 → 满足全功能基线（T8）；真机样本，与模拟器样本（API35→124.0.6367.219、API37.2→149.0.7827.5）分开记，不混填。
- WebView devtools socket：`/proc/net/unix` 无 `webview_devtools_remote` 条目（本测试构建 WebView 不可调试）→ 页内 Chromium 自证 **NOT AVAILABLE**，不伪造；如需内核自证需可调试构建。
- 交互 P0 六项（首屏完整/点击/输入发送/滚动/返回回前台/引导跳过）：**NOT RUN**（需人工在真机完成并录屏；Launch 截图 cold-*.png 只证明启动不白屏，不构成交互通过）。
- 降级路径：主版本 159 ≥120，降级分支不适用本机。

**证据**：`20261223T131700Z/03-webview-sockets.txt`（空，原样）；`../01-device-baseline/20261223T131400Z/06-dumpsys-webviewupdate.txt`；`../05-startup-latency/20261223T131600Z/screens/*.png`。
