# S-2 · bionic 起引擎

> **状态（2026-12-23 t12 同步）**：🟡 **设备运行期未开始、无真机 Go/No-Go；仅构建机静态 + 模拟器翻译层功能探针** · T001 arm64 构建机产物已出但有两处链接缺陷；T001-L（t9）修复与新产物**尚未落仓**，T001-X64（t2）仍在进行中、未落仓。R4 探针（t5，`1e0e26a`）只在模拟器 x86_64 翻译层、uid=2000 shell 域验证了 libnode.so + 重编 N-API 插件调用成功，**不是完整引擎起服、不是应用进程 APK 语义、不是设备运行结果**。**S-2 的模拟器功能验证按后续 t17（运行入口/transport）等推进；真机出口仍是 arm64 真机 R4**。设备就绪按 [`docs/RUNBOOK-device.md`](../docs/RUNBOOK-device.md) 执行，并在 [`evidence/S-2/README.md`](evidence/S-2/README.md) 逐项回填原始输出与判定。**D-4 已拍板**：APK minSdk 31（Android 12）/targetSdk 36；引擎 native 的 NDK 目标 API 26 是编译参数，不因 minSdk 31 重编。**D-3 已拍板 A**：产品首发从 APK 内嵌出厂 `engine.zip` 首次装载；本手册验证的是设备上 bionic 能否拉起引擎，装机交付形态以决策记录/PRD §4.6 为准。

**问题**：`dsh --profile dsh-mobile` 能否在安卓上由 Node ≥24.22.3 拉起，webserver 绑 `127.0.0.1:0`？
**Go/No-Go**：引擎进程存活、health OK、WebView 能打开签名入口 URL → Go。

## 前置（依赖 T001）

- `engine/prebuilts/` 有 arm64-v8a 的 `libnode.so`（T001 产物；gitignore 不入仓）与头文件；T001-X64 为第二 ABI 构建侧线（是否进首发包是待确认 U-1，不是 D-3/D-4 的未决项）。
- NDK r27+、JDK 17+、Android SDK platforms；**API 口径分离**：引擎 native 用 NDK 目标 **API 26**（`ANDROID_API=26` 是编译参数，不因 D-4 改为 31）；壳 APK 安装基线 **minSdk 31 / targetSdk 36**（D-4，用户 2026-12-23 拍板）。设备测试需 Android 12+；x86_64 模拟器可选仅作非 arm64 对照，不是真机替代。
- **状态口径（2026-12-23）**：T001 只到构建机静态/链接期；R4 探针是模拟器翻译层 shell 域功能证据，二者都不是设备运行证据。T001-L（t9）修复/新产物与 T001-X64（t2）均未落仓，本手册不引用为通过输入；设备侧最小用例模板见 [`evidence/S-1/README.md`](evidence/S-1/README.md)，真机 dlopen 待补；即使通过也只覆盖 addon 加载，不替代本手册。不预填任何判定。

## 步骤

1. **hello-node**：壳内 `System.loadLibrary("node")`，JNI 调 `node_start` 跑一个 hello world（验证 libnode 产物可用）。
   - 可先做设备侧最小用例「hello-addon dlopen / N-API 解析用例」（模板 [`evidence/S-1/README.md`](evidence/S-1/README.md)）隔离 addon/运行时问题；其 Go 不替代本步骤壳内 hello-node 的验收。
2. **profile 模板**：首次启动写 `files/dsh-home/profiles/dsh-mobile`（07-android-profile-template 已 retired，由壳自带模板生成，见台账）。
3. **拉引擎**：前台服务 `:engine` 启动 `dsh --profile dsh-mobile`，捕获 stdout/stderr。
   - webserver 打印实际端口（随机端口），壳读取后拼签名入口 URL。
   - **已侦察确认（evidence/S-1-recon-0.3.0-rc.4.md）**：`dsh-host-webserver` 的 `port: 0` = OS 分配随机端口（`listenedPort = server.address().port`），通配地址 0.0.0.0 被显式拒绝——回环绑定是引擎设计的安全属性；入口 token 直接复用上游签名 URL（带 token 打开 → 收签名 cookie → 重定向），壳无需自研鉴权。
4. **握手**：壳拿端口 + token，WebView 加载 `http://127.0.0.1:<port>/?token=<t>`，首页渲染（S-1 的真引擎复测）。
5. **存活**：切后台 10 分钟回前台，进程仍在、端口未漂移（socketpair 桥不断）。
6. **崩溃恢复**：`kill -9` 引擎进程，壳自动重启并恢复会话（幂等）。

## 通过标准

- [ ] hello-node 在目标 ABI（arm64-v8a 真机；x86_64 模拟器仅可选对照）通过
- [ ] 引擎拉起 <10s（从点击到首页可见），webserver 绑定 127.0.0.1:0
- [ ] 签名 URL 打开后 S-1 主链路全绿
- [ ] 后台 10min 存活；kill -9 后自动恢复

## 证据

`spike/evidence/S-2/`：启动日志、端口协商记录、存活截图、崩溃恢复时序。真机原始输出登记槽位与不预填的 Go/No-Go 见 RUNBOOK §2；D-3 首发内嵌口径下，首启应来自 APK 内嵌出厂 `engine.zip`，真实成品装载实测仍待 T102/T103。

## 失败处理

- libnode 产物崩 → 回 T001 排（原生崩溃最难排，先 hello-node 隔离变量）。
- dsh 启动即退 → 查 profile 模板与补丁池（04/05/13 待重锚的补丁此时还没进，先裸跑上游）。
