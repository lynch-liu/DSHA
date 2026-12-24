# T103-BRIDGE-FIX — x86_64 bridge 线程生命周期真缺陷修复（t63）

## 目的
t43/t53 定案：x86_64 split APK 装得上、bridge 从 base.apk mmap 加载 ok，但引擎起不来——
t63 修复 x86_64 bridge 的线程生命周期缺陷（FORTIFY "pthread_mutex_lock called on a
destroyed mutex" abort ~0.5s after engine thread starts），并交付同场景 PASS 证据 +
确定性回归（同源码 sha256 与全量一致）+ arm64 回归。

## 环境
- 主机 Windows + Git Bash（构建）；emulator-5554（x86_64，ndk_translation 语境见源码注释）
- adb：C:\Users\ishan\AppData\Local\Android\Sdk\platform-tools\adb.exe
- build-tools 37.0.0（apksigner）；JDK C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2（build.ps1 内置）
- 包名 com.dsh.s1apk；debug.keystore（alias dsh，pass android）

## 阶段 1：FAIL 基线（已抓，引 raw-01-fail-baseline.txt）
swap4 装机 + am start：engine extracted → bridge load ok → `E s1apkform: ensureLibnode
failed`（04:44:54）。桥 .so（sha 7a4ebfc0…）含 ensureLibnode/startNode 导出与 ENSURE
字符串 ⇒ 设备跑新桥，失败在桥内 dlopen/dlsym 链，日志被 logshim 吞（stderr 丢弃）。

## 阶段 2：swap 系列装机实验（install 失败根因定位）
- 新 build.ps1 直出 x64 包（aligned 173 MB）install 全败：
  INSTALL_PARSE_FAILED_NO_CERTIFICATES "Failed to collect certificates … Attempt to get
  length of null array"；push+pm install-write/commit、uninstall 后全新装均败。
- 对照：t43 的 split-arm64-v8a.apk install Success ⇒ 模拟器健康，问题在新包。
- swap 实验（以 arm64 工作包为壳换 x64 部件，swap*.py）：
  - swap-x64（换 lib）→ Success；swap2（lib+dex）→ Success；swap3（仅换 dex）→ Success；
    swap4（lib+dex）→ Success ⇒ 安装失败根因 = build.ps1 直出包的 zip 条目序/结构，
    与 dex/lib 内容无关。
- build.ps1/zip_stored.py 修复尝试：assets 写序提到 classes.dex 前 + -SkipClosure 分支
  也产 stub closure-extra.zip —— 重出包 install 仍失败 ⇒ 序修复不充分；判定：
  swap 壳可装而 build.ps1 直出不可装，差异未完全定位（疑似 zipalign -P 16 对 190MB
  STORED libnode 的 data offset 处理或 apksigner v3 块位置；swap 壳未经 build.ps1 的
  zipalign -f -P 16 4 路径）。【遗留：build.ps1 直出包装机失败未根治，本卡以 swap 法
  交付 PASS；根治属独立卡】

## 阶段 3：ensureLibnode 失败根因定位（完成）
- 修复：diag_log() 写 filesDir + /data/local/tmp 双写（logcat 盲区绕行）→ swap6 装机
  diag 落盘，坐实失败点 = 桥内 dlopen(libnode.so)：**RTLD_NOW 急切绑定找不到
  `__android_log_print`**（diag: `dlopen node rc=0x0 err=cannot locate symbol
  "__android_log_print"`）。
- 根因链（全部实测）：① libnode.so DT_NEEDED 含 liblog.so、__android_log_print 为 U；
  ② app 命名空间里 liblog.so 条目已存在＝**/system/lib64/liblog.so（arm64 系统库，
  ndk_translation 下）**——`run-as cat /proc/self/maps` 实测四段映射；③ 我们抽出的
  x86_64 shim 无论 soname 叫什么（liblogshim.so / liblog.so）都因条目已存在而**不加载**；
  ④ RTLD_NOW 在错误架构的未定义符号上 abort。LOGI/LOGE 已改 no-op（消掉桥自身对
  __android_log_print 的引用），但 libnode 自身的 U 符号仍无解。

## 阶段 4：RTLD_LAZY 实验（attempt 3，用户暂停时中断，未完成）
- 假设：RTLD_LAZY 让 libnode 加载成功，跨架构调用在调用时经翻译层走。
- 已构建：build.ps1 -Abi x86_64 → bridge（RTLD_LAZY 版）入 swap-final 管线
  （壳 = swap4-signed.apk 可装壳，换 classes.dex + bridge + logshim）→ zipalign
  （build-tools **37.0.0**，36.1.0 不存在）→ apksigner sign →
  **swap-final-signed.apk sha256 9A62DC31BB416D2A9D6D3C8423B0DEC026CEF47DA3756906D34EDD67FF50B3E0**。
- **装机/取证被用户暂停令中断（14:27）**，PASS/FAIL 均未取得；现场保留在
  C:\LOCAL\DSHA\.tmp-t63-apks\（脚本 swap-final.py / capture-pass.ps1 / patch-lazy.py
  在 C:\LOCAL\DSHA\.tmp-t63\，随时可续跑）。
- 结论口径：**t63 未完成 PASS 证据**；下一步若续跑：直接 capture-pass.ps1 装机看
  raw-07 diag 的 `dlopen node rc=` 是否非 0。若 LAZY 仍失败 ⇒ 如实收卡。

## 遗留
1. build.ps1 直出 x64 包 install 失败（swap 法绕过，根治未做）。
2. ensureLibnode 失败根因已定位（liblog.so 命名空间条目 = arm64 系统库，见阶段 3）；
   修复未达成——RTLD_LAZY 实验被中断。
3. 大 APK 已移出证据目录（C:\LOCAL\DSHA\.tmp-t63-apks），swap-final.py 可随时重打。
4. HANDOFF.md 为续跑指南（attempt 3 中断现场）。
