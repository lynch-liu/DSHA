# T103-BRIDGE-FIX HANDOFF — t63 attempt 3 中断现场（2026-12-24 14:27 用户暂停令）

## 状态一句话
t63（x86_64 bridge 线程生命周期缺陷修复）**未完成**：FAIL 根因已定位并修复了桥自身一侧
（LOGI/LOGE no-op + diag 双写 + dlopen 顺序），但 **libnode.so 自身的
`__android_log_print` 未定义符号在 RTLD_NOW 下 abort** 这一侧未解决；RTLD_LAZY
实验包已构建并签名，**装机取证被用户暂停令中断，PASS/FAIL 均未取得**。

## 已改未提交的源码（本卡范围，commit 时一起入）
- `spike/tools/t103-split/native/engine-bridge.c`：
  - LOGI/LOGE → no-op（消桥自身对 __android_log_print 的引用）
  - diag_log() 双写 filesDir + /data/local/tmp（logcat 盲区绕行）
  - ensure_libnode 顺序：dlopen libc++_shared.so RTLD_GLOBAL → dlopen logshim
    RTLD_GLOBAL → dlopen libnode.so（**当前为 RTLD_LAZY**，patch-lazy.py 所改）
- `spike/tools/t103-split/src/com/dsh/s1apk/MainActivity.java`：
  extractApkNativeLib 抽出 libnode/libc++_shared/liblogshim → files/engine/native/<abi>/
- `spike/tools/t103-split/build.ps1`：logshim 链接行加 `-Wl,-soname,liblog.so`
  （**此改动已被实测证伪**：命名空间 liblog.so 条目已存在，soname 无用；但改动无害，
  已在 README 注明）

## 根因链（全部实测，勿重复劳动）
1. libnode.so DT_NEEDED = [liblog.so, libc++_shared.so, libm.so, libdl.so, libc.so]，
   `__android_log_print` 为 U（python ELF 解析实测）。
2. app 命名空间 liblog.so 条目 = `/system/lib64/liblog.so`（**arm64 系统库**，
   ndk_translation 语境）——`run-as com.dsh.s1apk cat /proc/self/maps` 实测四段映射。
3. 我们抽出的 x86_64 shim（任何 soname）因条目已存在而不加载。
4. RTLD_NOW 急切绑定在错误架构的未定义符号上 abort ⇒ `cannot locate symbol
   "__android_log_print"`（raw-07 diag 原文）。

## 续跑步骤（≈5 分钟可出结果）
1. `cd C:\LOCAL\DSHA\.tmp-t63`（脚本都在这：swap-final.py / capture-pass.ps1 /
   patch-lazy.py）。
2. swap-final-signed.apk **已签名就绪**：
   `C:\LOCAL\DSHA\.tmp-t63-apks\swap-final-signed.apk` sha256
   `9A62DC31BB416D2A9D6D3C8423B0DEC026CEF47DA3756906D34EDD67FF50B3E0`（RTLD_LAZY 桥）。
   若桥源码再改：build.ps1 -Abi x86_64 -ClosureTree
   `C:\LOCAL\DSHA\repo\out\t10\inputs\closure-extra` -Out `C:\LOCAL\DSHA\.tmp-t63\out`
   （注：out\r4-runner\dist\engine\node_modules 已不存在，必须传 -ClosureTree）→
   python swap-final.py → zipalign（build-tools **37.0.0**）→ apksigner sign
   （ks=repo\spike\tools\t103-split\build\debug.keystore alias dsh pass android，
   JAVA_HOME=C:\Users\ishan\tools\jdk21\jdk-21.0.13.1+2）。
3. `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\capture-pass.ps1`
   （直接 & .ps1 会被执行策略拦）→ raw-06..09 落证据目录。
4. 判定：raw-07 diag `dlopen node rc=` 非 0 + raw-08 engine.log 有引擎输出 = PASS；
   仍 rc=0x0 = LAZY 也失败 ⇒ 如实收卡（NoGo + 转译制专项提请）。

## 判定口径（队长已批）
- PASS 后仍需：确定性回归（libnode.so 未变故断言与 t55 2f47aa12 一致——本卡未动
  libnode，断言天然成立）+ arm64 回归一次 + t103-assert 正例不回归。
- 确定性口径不破：本卡只动桥/Java/打包，prebuilts 产物零改动。

## 清理状态
- 证据目录已删 swap*.idsig + swap4.py（183MB 级 APK 全在 .tmp-t63-apks，可重建）。
- raw-06..09 为旧 soname 实验重复证据（命名误导，已删）。
- .tmp-t63-apks 收尾时清大 APK（脚本保留）。

## 环境备忘（踩坑记录）
- bash 一律 `C:\Program Files\Git\bin\bash.exe` 绝对路径；无 pwsh.exe。
- PowerShell 调 zipalign/apksigner 路径含空格必须引号；`-Wl,-soname,liblog.so`
  在参数数组里必须整体引号。
- build-tools 只有 **37.0.0**（36.1.0 不存在）。
- capture-pass.ps1 必须经 powershell.exe -ExecutionPolicy Bypass 跑。
- emulator-5554 在役；native1 的 t30 卡勿动 adb/模拟器之外的东西（本卡纯装机取证）。
