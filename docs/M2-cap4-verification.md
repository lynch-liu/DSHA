# FR-CAP-4 后台屏降级语义 · M2a 实现与验证记录

任务 t3 [t-cap4] · 实现者 bgscreen-dev · 2026-12-26 · 分支基线 HEAD d48ce7e

## 范围（M2a 出口口径，PRD 6.2 + D-10）

- Android 14+（API 34+）且**有 shell 身份**时 app_launch 自动建后台屏；失败把原因带回（lastDisplayError）。
- API 31–33：**优雅降级**——给出 lastDisplayError 并以非虚拟屏路径继续；**不抬 minSdk**（minSdk=31 不变，D-4 追认）。
- 完整虚拟屏功能（shell 通道建屏、am start --display、静音、空闲释放）归 **M2b**（D-10）。

## 改动

| 文件 | 改动 |
|---|---|
| android/src/com/dsh/shell/BackgroundScreen.kt（新增） | 运行时门控 + 降级语义 + lastDisplayError 状态 + M2b 接缝（shell 通道就绪钩子 / createDisplaySeam） |
| android/src/com/dsh/shell/CapabilityFileTools.kt | Outcome 增加 lastDisplayError 字段（additive，默认 null；ok/err 伴生函数兼容） |
| android/src/com/dsh/shell/CapabilityDeviceTools.kt | appLaunch 接入门控：降级原因进结果文本 + lastDisplayError，launch 本身永不被后台屏失败阻塞 |
| android/src/com/dsh/shell/CapabilityHub.kt | toolResult 把非空 lastDisplayError 平铺到 ToolResult 顶层字段（ENGINE-CONTRACT 口径扩展） |
| js/packages/plugin-device/index.js | 桥失败路径把 lastDisplayError 以 `[lastDisplayError] …` 追加进抛给模型的 Error detail（plugin 只透传 content，顶层字段在此补齐模型可见性） |

未触碰：EngineInstaller.kt、cordis.patch.yml×2（他人 WIP）；未改 AndroidManifest（minSdk 31 不变）。

## 语义（BackgroundScreen.gate）

- SDK 31–33（含带 shell 身份）→ Degraded：「the background screen needs Android 14+ (API 34); this device runs API <sdk>; app_launch opens on the user's screen」
- SDK ≥34 无 shell 身份 → Degraded：「no shell identity: the background screen needs shell identity (Shizuku or DSH's own ADB channel); …」
- SDK ≥34 且 shell 身份 → Available → 走 createDisplaySeam（默认失败：未注册 shell 通道）→ lastDisplayError = 原因，调用方继续前台启动
- 建屏成功 → clearLastDisplayError + 报告 display id（M2b 接管后生效）

## 验证

### 1) JVM 回归（API 中立，无需设备）

```
kotlinc -jvm-target 17 -cp android.jar -d build/cap4-test-out \
  src/com/dsh/shell/BackgroundScreen.kt src/com/dsh/shell/CallRegistry.kt \
  src/com/dsh/shell/CapabilityFileTools.kt test/com/dsh/shell/BackgroundScreenTest.kt
java -cp out;kotlin-stdlib.jar;android.jar com.dsh.shell.BackgroundScreenTest
```

结果：**30/30 PASS，ALL PASS**（API31/32/33 带身份也降级且记 lastDisplayError；API34/35/37 无身份降级；API34+身份 Available 且接缝失败降级；建屏成功清错误并报 display id；降级路径不抛；Outcome 三态携带 lastDisplayError）。

### 2) APK 构建（kotlinc→d8→aapt2→zip→apksigner，build.ps1）

- `-Arm64Only`（真机口径）：kotlin/dex/aapt2/stage 全过（apksigner 步骤与本改动无关的环境性 IO 报错，改手动签名成功）→ build/dsh-cap4.apk
- `-DualAbi`（模拟器口径，含 x86_64）：**BUILD OK** → build/cap4-dual.apk (267,879,778 bytes)

### 3) 模拟器 API35（dsh_x86_64）端到端

（待填：安装 cap4-dual.apk → adb reverse 8787 → fake-llm 全流程 → app_launch 结果文本含「background screen unavailable: the background screen needs Android 14+ (API 34); this device runs API 35 …」且 ok=true、lastDisplayError 顶层字段在场。）

### 4) 真机 d25353bb（API37）

按任务口径由 captain 串行安排；本次实现轮不占用真机。
