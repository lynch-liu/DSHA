# S-2 · bionic 起引擎

> **状态（2026-12-22 同步）**：⏳ **未开始（尚无实测证据，不预填结论）** · 前置：T001 libnode 产物线 🚧 进行中（按任务看板：手工驱动 Release 编译已到 v8 阶段；最终产物未交付、hello-addon 设备 dlopen 未跑通）+ 真机/模拟器接入 · 设备就绪后按本手册执行，并在 [`evidence/S-2/README.md`](evidence/S-2/README.md) 逐项回填原始输出与判定。

**问题**：`dsh --profile dsh-mobile` 能否在安卓上由 Node ≥24.22.3 拉起，webserver 绑 `127.0.0.1:0`？
**Go/No-Go**：引擎进程存活、health OK、WebView 能打开签名入口 URL → Go。

## 前置（依赖 T001）

- `engine/prebuilts/` 有 arm64-v8a 的 `libnode.so` + headers（T001 产物）。
- NDK r27+、JDK 17+、Android SDK platforms;android-<minSdk>。
- **状态口径（2026-12-22）**：T001 以任务看板为准仍 🚧 进行中（手工驱动 Release 编译到 v8 阶段），最终产物未交付；构建机侧 arm64 addon 编译 + N-API 符号导出表对齐只是静态/链接期证据，**不等于运行通过**。设备侧最小运行期用例先记在 [`evidence/S-1/README.md`](evidence/S-1/README.md)（模板，待实测）；它通过也只覆盖 addon 加载，不替代本手册。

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

- [ ] hello-node 在目标 ABI（arm64-v8a 首发；x86_64 模拟器可选）通过
- [ ] 引擎拉起 <10s（从点击到首页可见），webserver 绑定 127.0.0.1:0
- [ ] 签名 URL 打开后 S-1 主链路全绿
- [ ] 后台 10min 存活；kill -9 后自动恢复

## 证据

`spike/evidence/S-2/`：启动日志、端口协商记录、存活截图、崩溃恢复时序。

## 失败处理

- libnode 产物崩 → 回 T001 排（原生崩溃最难排，先 hello-node 隔离变量）。
- dsh 启动即退 → 查 profile 模板与补丁池（04/05/13 待重锚的补丁此时还没进，先裸跑上游）。
