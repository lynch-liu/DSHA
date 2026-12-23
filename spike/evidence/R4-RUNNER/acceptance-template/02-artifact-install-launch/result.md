# 02 · APK 安装与启动 — result

**状态：PASS（自动部分：安装+多轮启动+哈希核对）**

- 候选：native1 T103-INSTALL 产物 `spike/tools/t103-install/build/t103-test.apk`（回退链首选），24,167,154 B，sha256 `3590780f4ccea1cdc1be5368e7ec9975751dd964d60bebafafe140b1ff05376f`，applicationId `com.dsh.t103`，Launcher `com.dsh.t103.MainActivity`。
- 安装：`adb install -r` Success（增量+流式）；设备 base APK 哈希与主机候选**一致**（installed_sha256_matches_artifact=true）；primary_cpu_abi=arm64-v8a；versionName=null/versionCode=0（测试构建，如实记录）。
- 启动：3 冷 + 1 暖全部 `Status: ok`，无即时崩溃；截图 PNG 落盘（screens/cold-*.png、warm-01.png）。启动代理时延值见 05。
- 安装耗时：Success 往返 <1 s（含增量安装；§1.1 安装≤30s 无正式阈值，只报原值）。

**未覆盖**：首轮登录/引导/首次对话（T4，需测试账号人工）；成品首次内嵌解压（本包为测试壳）；真实签名/ABI 审核。

**证据**：`../05-startup-latency/20261223T131600Z/`（app/adb-install.txt、app/dumpsys-package.txt、app/installed-base.sha256.txt、launch/*、screens/*、summary.json）。
