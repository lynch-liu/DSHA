# S-1 侦察记录 · dsh 0.3.0-rc.4 Web 栈实况（本机构建机实测）

> 日期：2026-12-22 · 环境：Windows 工作区，Node v24.22.3，pnpm 11.28.5
> 方法：`pnpm add @deepseek-ai/dsh@0.3.0-rc.4 --ignore-scripts`，读包内 lib 与 README。

## 结论（影响 S-1/S-2 执行的手册修订）

1. **前端 dist 不在 npm tarball 里**
   - `dsh-web-app` 的 `lib/index.js:78` 用 `require.resolve("@deepseek-ai/dsh-web-frontend/package.json")` 定位 `dist/index.html`——这是 **workspace 包，npm 上不存在**。
   - README 明示：「The frontend must be built — a source checkout needs `pnpm run build` first; startup stops with a build hint when the dist is missing, **and there is no source-serving fallback**」。
   - **S-1 前置新增**：构建 dsh 源码 checkout（`pnpm install && pnpm run build`）产出 dist，或向 dsh 索要 dist 产物。这是 S-1 的第一个硬阻塞项，比 WebView 本身更早。

2. **webserver 绑定与 PRD 假设一致（已验证）**
   - `dsh-host-webserver/lib/index.js`：`port: z.natural().max(65535).required()`，**port=0 = OS 分配随机端口**（`listenedPort = server.address().port`），壳可读实际端口。
   - **通配地址被显式拒绝**：`host 0.0.0.0 is an unspecified (wildcard) address … binding every interface would expose remote code execution to the network`。回环绑定是引擎设计的安全属性，不是壳的事。
   - 明文 HTTP 绑非回环时打 warning；回环不受影响。

3. **入口 token 机制已存在（与 PRD 设计吻合）**
   - 启动 URL 携带「fresh process token」；浏览器打开后收签名 cookie 再重定向到无 token 的同目录（Token authentication plugin 贡献签名入口 URL）。
   - 壳侧 WebView 直接用带 token 的 URL 即可，无需自研鉴权。

4. **web profile 的组成**
   - `dsh --profile web`（= `dsh web`）；`dsh-web-app` 是粘合插件：dist 解析、对外 URL、bash 变量、plain-HTTP 警告。
   - 依赖树巨大（dsh 主包 dependencies 100+ 项，含 `dsh-terminal-bash`、`dsh-session-persistence-sqlite`、多个 `experimental-*` bundle）→ S-6 体积预算以真实依赖树为准。

## 对 Spike 手册的修订

- `spike/S-1-frontend-webview.md` 前置第 1 条改为：**先构建 dsh 源码 checkout 取得 dist**（`pnpm run build`），再谈 WebView 冒烟。
- `spike/S-2-bionic-engine.md`：端口协商无需自研——读 `webserver.listenedPort`；token 直接复用上游签名入口 URL。
- 新增风险登记：**dist 构建链**（workspace 包不进 npm）→ 每次引擎升级都要重建 dist；dist 产物如何进引擎增量包（PRD §4.1 目录）需 T302 前定稿。

## 证据文件

- `toolchains/_stub/node_modules/@deepseek-ai/dsh-web-app/lib/index.js`（dist 解析、警告）
- `toolchains/_stub/node_modules/@deepseek-ai/dsh-web-app/README.md`（build hint、token 流程）
- `toolchains/_stub/node_modules/.pnpm/@deepseek-ai+dsh-host-webse_*/node_modules/@deepseek-ai/dsh-host-webserver/lib/index.js`（port/host 校验）
