# SECURITY · 回环威胁模型与安全边界

| 项 | 内容 |
|---|---|
| 状态 | v1.0 · 随 M0 定稿（2026-12-22） |
| 适用 | DSH-Mobile（WebUI 承载版）全部壳侧与引擎侧安全设计 |
| 依据 | `docs/PRD-DSH-WebUI-Android.md` §5 / §10.1 / §12；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |

---

## 1. 资产与威胁模型

dsh Web 平面拥有 shell、任意文件读写与全部设备工具（读屏、短信、系统设置……），**等价于本机 root**。因此威胁模型的第一假设是：

> **同设备上的其他 App 是主要攻击者**——它可以直接连 `127.0.0.1:<port>`，也可以诱导用户安装恶意 Web-only 插件借 WebView XSS 打穿原生能力。

次要威胁：恶意/被劫持的引擎升级包、诊断包外泄凭据、局域网侧扫描。

| 资产 | 泄露后果 |
|---|---|
| 回环 webserver（shell + 文件 + 设备工具） | 手机被完全接管（最高危，R-6） |
| API key / DeepSeek 账号凭据 | 账户盗用 |
| 通知 / 短信 / 通讯录内容 | 隐私 |
| 会话数据（`DSH_HOME`） | 用户工作资产 |

---

## 2. 回环服务的暴露面控制（最高优先级）

控制矩阵（与 PRD §5.1 一一对应）：

| 控制 | 实现 | 证据 |
|---|---|---|
| **只绑回环** | `webserver.host = 127.0.0.1`（字面量）。**通配地址被上游显式拒绝**：`host 0.0.0.0 is an unspecified (wildcard) address … binding every interface would expose remote code execution to the network`——回环绑定是引擎设计的安全属性，不是壳的事 | PRD §5.1；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2（`dsh-host-webserver/lib/index.js` 实测） |
| **随机端口** | `port: 0` = OS 分配（`listenedPort = server.address().port`），每次引擎启动都换；壳从 `android/host/listen` 读实际端口 | PRD §5.1；侦察 §2 |
| **启动 token** | 复用上游 `dsh-host-authentication-token`：启动 URL 携带 fresh process token，浏览器打开后收签名 cookie 再重定向到无 token 的同目录；**壳不打开浏览器**，直接从 `android/host/listen` 拿到带签名的入口 URL 喂 WebView | PRD §5.1；侦察 §3 |
| **Origin/Host 围栏** | `trustedHosts = ["127.0.0.1:<port>", "[::1]:<port>"]`；Connection 检查 Host/Origin，拒绝 `localhost`（其他 App 可用 WebView 伪装 `localhost` → 不放行，除非用户在「局域网访问」显式开启） | PRD §5.1 |
| **无 TLS 但不出机** | 明文 HTTP 仅在回环上，永远不出网卡；不提供 `--public-url`；「局域网访问（调试）」是默认关闭的开发者选项，开启时强制展示风险并要求自选 IP + 固定 token | PRD §5.1 |
| **token 存活期** | token 与引擎进程同生命周期（进程重启即失效）；不写日志、不进诊断报告；壳经控制通道取 token，不持久化 | PRD §5.1 |
| **失败限流** | 5 次/分钟封禁本进程内该来源（红队用例见 §6） | PRD §10.1 R-6 |

明文 HTTP 绑非回环时上游打 warning；回环不受影响（侦察 §2）。

---

## 3. WebView 侧

| 控制 | 实现 |
|---|---|
| **不注入 `@JavascriptInterface`** | dsh 前端页面零 JS 桥——防 Web-only 插件的 XSS 直接打穿原生能力（PRD §5.2） |
| **原生交互通道** | 一律走 **`dshdroid://` scheme + `WebViewClient.shouldOverrideUrlLoading`**，与一条 `/android/host/rpc` HTTP 路由（由 `android-host` 插件注册，token 同源）完成（PRD §5.2） |
| 加固 | `setJavaScriptEnabled(true)`；DOM Storage 开；**禁 `allowFileAccess` / `allowContentAccess`**；`setAllowUniversalAccessFromFileURLs(false)`；mixedContentMode 默认；safeBrowsing 开（Chromium 105+） |
| 备选承载 | `WebViewAssetLoader` 把 `https://dsh.local/` 作为虚拟域（可选路径，PRD §13.3，仅作兼容兜底） |
| 文件上传 | `<input type=file>` → `ActivityResultContracts.OpenMultipleDocuments/GetContent`，取持久 URI 权限后拷进 `HOME` |
| 下载 | `Content-Disposition` / APK 链接 → `setDownloadListener` → 系统下载或 `PackageInstaller` |
| 新窗口 | `setSupportMultipleWindows(false)`；`target=_blank` 由 `CreateWindow` 回调转同源内部导航或外链（外链必须用户确认） |
| 外链纪律 | 外链、`intent://`、`market://`、`tel:`、`mailto:`、非 http(s) scheme 一律交系统且先确认；`dshdroid://` 由壳消费（FR-UI-6，深链白名单） |
| 内核门槛 | WebView 内核 <120 → 原生提示页 + 跳市场升级，可选「仍要尝试（只读降级）」（FR-UI-10） |

深链约定（PRD §13.2）：`dshdroid://permissions`、`dshdroid://engine`、`dshdroid://diagnostics`、`dshdroid://web/settings`、`dshdroid://web/session/<id>`。

---

## 4. 能力与授权分层（沿用 DSH-Android 两层模型）

| 层 | 机制 | 出处 |
|---|---|---|
| 引擎侧 | `android-guard` hardline 拒绝清单（`rm -rf /`、刷分区、恢复出厂、卸载系统包、`curl\|sh` …）任何模式下拒绝；只读命令与 `HOME`/`TMPDIR` 内 write/edit 不打扰 | PRD §5.3 |
| Web 侧 | dsh 自带 permission presets UI（仅可查看 / 询问 / 完全访问）+ `ui-permission`；**壳不再实现审批卡片** | PRD §5.3 |
| dangerous 强制确认 | `sms_send`、`notification_reply` 在 `plugin-device` 强制 `ask`，即使用户选完全访问——与 DSH-Android 一致，M1 用测试固化 | PRD §5.3 |
| 无人值守 | 白名单工具自动允许，其余拒绝；`ask_user_question` 直接答「没人在场」 | PRD §5.3 |
| 锁屏 | `needsUnlock` 工具挂起 + 通知「解锁后继续」 | PRD §5.3 |
| 凭据 | API key / 账号凭据 / token 存 `SecretStore`（Android Keystore 加密、`noBackupFilesDir`）；不进 engine.zip、不进日志、不参与云备份（`dataExtractionRules` 排除） | PRD §5.3 |
| 预算 | 会话/每日 token 与费用上限由 `android-guard` 检查，配置入口在原生标签页（FR-SET-2） | PRD §5.3 |

---

## 5. 供应链

| 环节 | 控制 |
|---|---|
| 依赖获取 | dsh / pnpm / 依赖全来自 npm，lockfile 精确锁定 + sha512 校验（复用 `js/scripts/fetch-locked.mjs` 思路） |
| engine.zip | CI 用 `scripts/make-zip.py` 确定性打包（排序、固定 mtime、拒绝符号链接）；升级清单 **Ed25519 签名**，公钥内置 APK 且可随 APK 轮换（PRD §7.3） |
| 原生产物 | libnode/librg/libdshengine 走「预编译 + 哈希校验」（复用 DSH-Android `native/prebuilt.sh fetch`），标签 = Node 版本 + 全部原生补丁哈希 |
| 内置 Shizuku APK | 构建期 `tools/fetch-shizuku.sh` 下载 + 校验哈希与签名（Apache-2.0，许可声明保留） |
| 插件安装 | Web-only 门禁拆除后（FR-SET-7）只拦原生模块插件；坏插件致引擎启动失败 → 崩溃归因 + 安全模式（暂停三方插件，FR-SET-8） |

---

## 6. 红队用例与发布验收（安全 DoD）

| # | 用例 | 期望 | 出处 |
|---|---|---|---|
| SEC-1 | 从另一个测试 App `curl 127.0.0.1:*`（无 token） | 401/403，拒绝 | PRD §12、R-6 |
| SEC-2 | Origin/Host 伪装 `localhost` 的请求 | 不放行（除非显式开启局域网访问） | PRD §5.1 |
| SEC-3 | 诊断包导出 | 不含 key / token / 用户文件路径明细，发送前完整预览 | FR-DIAG-3 |
| SEC-4 | WebView 内核过低（Android 10 默认 83） | 降级提示页，不白屏死循环 | FR-UI-10 |
| SEC-5 | 篡改 engine.zip（sha256/签名不符） | 拒绝安装、不切换 `current` | FR-UPG-2 |
| SEC-6 | 注入恶意 Web-only 插件（XSS 尝试调原生桥） | 无 `@JavascriptInterface` 可打；`dshdroid://` 白名单外跳转被拦 | §3、FR-UI-6 |
| SEC-7 | 引擎重启后旧 token | 失效，WebView 重新加载新签名入口 URL，不残留旧 token | FR-ENG-4 |
| SEC-8 | 升级探针失败 | 自动回滚，旧版本继续可用 | FR-UPG-3 |

---

## 7. 引用索引

| 结论 | 出处 |
|---|---|
| 回环绑定 / 随机端口 / 通配地址显式拒绝 | `spike/evidence/S-1-recon-0.3.0-rc.4.md` §2（`dsh-host-webserver/lib/index.js` 实测） |
| 入口 token 复用上游签名入口 URL | 同上 §3；PRD §5.1 |
| WebView 不注入 JS 桥、深链通道 | PRD §5.2、§13.2 |
| 能力/授权两层模型、凭据存储 | PRD §5.3 |
| 供应链与签名 | PRD §5.4、§7.3 |
| 红队与发布安全验收 | PRD §10.1 R-6、§12 |
