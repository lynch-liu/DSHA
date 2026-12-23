# 01 · 设备身份与接入资格 — result

**状态：PASS（脚本自动门槛全过；GPU 硬件生效③④待人工）**

- 序列号 d25353bb，state=device，adb 1.0.41；OnePlus HD1913（7T Pro），Android 12/API 31，security_patch 2022-12-05，build SKQ1.211113.001 / display HD1913_11_F.22。
- ABI：ro.product.cpu.abi=arm64-v8a，abilist 含 arm64-v8a，uname -m=aarch64，qemu 信号 0 → 真 arm64 物理机（A3 过）。
- API 31 ∈ 31–36（A4 过）；SELinux Enforcing 零售默认（A6 过）；WebView com.google.android.webview 159.0.8154.107，major 159 ≥120（A7 全功能基线过）。
- /data/local/tmp 可写、存储与工具位记录于 raw 文件（A8 过）；CLK_TCK=100 实测非假设；PAGESIZE=4096 → 16 KB 加载项本机 N/A。

**GPU 组合判据**：①非模拟器 ✓；②GLES 行 "Qualcomm, Adreno (TM) 640, OpenGL ES 3.2 V@0502.0"、无软件渲染 token ✓；③ro.hardware.egl/vulkan=adreno 与②一致（待人工复核记录）；④实际帧输出人工确认 **NOT DONE**。

**证据**：`01-device-baseline/20261223T131400Z/`（summary.json、02-getprop.txt、06-dumpsys-webviewupdate.txt、07-dumpsys-SurfaceFlinger.txt、12-getconf-pagesize.txt 等 16 个原始文件 + manifest.sha256）。
