# SECURITY · 回环威胁模型与安全边界

| 项 | 内容 |
|---|---|
| 状态 | v1.0 · 随 M0 定稿（2026-12-22） |
| 适用 | DSHA（WebUI 承载版）全部壳侧与引擎侧安全设计 |
| 依据 | `docs/PRD-DSH-WebUI-Android.md` §5 / §10.1 / §12；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |
| 拍板同步（2026-12-23） | 只同步口径，不把设计当实测。**D-4：APK `minSdk = 31`（Android 12）、`targetSdk = 36`**；这不扩大权限，也不能去掉 target 36 下的限制。**D-3：首发引擎随 APK 内嵌**；出厂 `engine.zip` 仍须校验/验签/路径越界检查，首次不联网下载引擎，M3 OTA 的安全要求不变。引擎 native 的 NDK 目标 API 26 是编译参数，与 APK minSdk 31 分立；T001/T001-X64 产物不作废、不重编。**D-8：项目名统一为 DSHA**；三条目标复核中 **「Shizuku + 无障碍授权后进行手机操作」扩大了授权面**（无障碍服务是高危授权，滥用面＝读屏+点按+输入全量接管），安全边界须随 FR-CAP-7（M1+ 规划）增补：能力总开关、每次高危操作确认、Shizuku 未就绪时不得降级为隐式授权；后台定时唤醒（G8）不新增攻击面，但保活常驻通知须可关闭。集成方式留 M1+ 规划，本节只登记安全影响 |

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

**D-4 下的明文边界**：Android 9（API 28）起 `usesCleartextTraffic` 默认禁用，本应用覆盖 Android 12+，因此回环 HTTP/WS 不能依赖系统默认放行。探针实测可走 HTTP 依赖其 Manifest 显式 `usesCleartextTraffic="true"`（仅探针取值，不是产品配置）；正式壳不得照抄成全局放行，应使用受控的 Network Security Config 最小范围（仅所需 loopback/调试域名）或其他受控本地来源，并在 Android 12+ 实测。此为 M1 T107/T104 的实现约束，当前未实现。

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
| 平台基线与内核版本 | D-4 定 APK `minSdk = 31`（Android 12）、`targetSdk = 36`；系统 API 级别不等于 WebView 内核版本，Android 12+ 仍可能未更新而低于 Chromium 120（机制确定；真机覆盖待测）。低内核提示与「仍要尝试」防白屏不可因 minSdk 抬高而移除；截至 2026-12-23 S-1 仅 Host 阻塞下的模拟器样本，不能写成兼容达标或 No-Go |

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
| engine.zip | CI 用 `scripts/make-zip.py` 确定性打包（排序、固定 mtime、拒绝符号链接）；升级清单 **Ed25519 签名**，公钥内置 APK 且可随 APK 轮换（PRD §7.3）。**D-3 A**：首发出厂包随 APK `assets` 内嵌，首次装载仍做完整性校验（`.installed` 最后写、整树原子切换、失败不切换 `current`），不实现首启下载分支；M3 OTA 下载/验签/回滚保持。出厂包尚待 T102/T103 实现与验证 |
| 原生产物 | libnode/librg/libdshengine 走「预编译 + 哈希校验」（复用 DSH-Android `native/prebuilt.sh fetch`），标签 = Node 版本 + 全部原生补丁哈希。**当前 T001 自建产物线**：NDK 目标 API 26（native 编译参数，不因 APK minSdk 31 重编），真机运行仍待 R4；原生 N-API 插件必须正确声明对 libnode 的链接依赖（如 `-lnode` / `DT_NEEDED: libnode.so`），不得交付像 T001 临时 `hello-addon.so` 那样缺依赖的产品插件；**t15 已验证（模拟器应用进程，证据 `spike/evidence/S-2-EMU/APP-PROCESS-DLOPEN.md`）：DT_NEEDED 形态 dlopen 全绿、无需 shim，标准形态在应用进程同样 `cannot locate symbol "napi_create_function"` 失败——该规范从"未验证"升为"已验证"，构建期断言（`build-addon.ps1` 强制 `-lnode`）保持** |
| 内置 Shizuku APK | 构建期 `tools/fetch-shizuku.sh` 下载 + 校验哈希与签名（Apache-2.0，许可声明保留） |
| 插件安装 | Web-only 门禁拆除后（FR-SET-7）只拦原生模块插件；坏插件致引擎启动失败 → 崩溃归因 + 安全模式（暂停三方插件，FR-SET-8） |

---

## 6. 红队用例与发布验收（安全 DoD）

| # | 用例 | 期望 | 出处 |
|---|---|---|---|
| SEC-1 | 从另一个测试 App `curl 127.0.0.1:*`（无 token） | 401/403，拒绝 | PRD §12、R-6 |
| SEC-2 | Origin/Host 伪装 `localhost` 的请求 | 不放行（除非显式开启局域网访问） | PRD §5.1 |
| SEC-3 | 诊断包导出 | 不含 key / token / 用户文件路径明细，发送前完整预览 | FR-DIAG-3 |
| SEC-4 | WebView 内核过低（例：Android 12+ 设备未更新 WebView，内核仍低于 120；API 级别高不等于内核新） | 降级提示页，不白屏死循环；不得因 D-4 minSdk 31 删除 | FR-UI-10 |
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
| D-3/D-4 拍板口径与边界 | PRD §4.6；`docs/decisions/D-3-engine-delivery.md` §7；`spike/evidence/R4-RUNNER/TRANSPORT.md` §3（明文/minSdk 31）、`spike/evidence/S-1/webview-smoke/README.md` §2（探针 cleartext 实测与 M1 建议） |
