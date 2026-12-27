# SECURITY · 回环威胁模型与安全边界

| 项 | 内容 |
|---|---|
| 状态 | v1.1 · M0 威胁模型基线（2026-12-22）+ **t80–t88 已实现安全边界快照（2026-12-27）**，见 §8 |
| 适用 | DSHA（WebUI 承载版）全部壳侧与引擎侧安全设计 |
| 依据 | `docs/PRD-DSH-WebUI-Android.md` §5 / §10.1 / §12；`spike/evidence/S-1-recon-0.3.0-rc.4.md` §2/§3 |
| 拍板同步（2026-12-23） | 只同步口径，不把设计当实测。**D-4：APK `minSdk = 31`（Android 12）、`targetSdk = 36`**；这不扩大权限，也不能去掉 target 36 下的限制。**D-3：首发引擎随 APK 内嵌**；出厂 `engine.zip` 仍须校验/验签/路径越界检查，首次不联网下载引擎，M3 OTA 的安全要求不变。引擎 native 的 NDK 目标 API 26 是编译参数，与 APK minSdk 31 分立；T001/T001-X64 产物不作废、不重编。**D-8：项目名统一为 DSHA**；三条目标复核中 **「Shizuku + 无障碍授权后进行手机操作」扩大了授权面**（无障碍服务是高危授权，滥用面＝读屏+点按+输入全量接管），安全边界须随 FR-CAP-7（M1+ 规划）增补：能力总开关、每次高危操作确认、Shizuku 未就绪时不得降级为隐式授权；后台定时唤醒（G8）不新增攻击面，但保活常驻通知须可关闭。集成方式留 M1+ 规划，本节只登记安全影响 |

> **实现态附注（2026-12-27）**：§1–§6 是目标威胁模型/DoD，除 §8 明确列出的已实现缓解外，不能把「写在设计表里」当作当前 APK 已具备的控制。例如官方登录的 CSP 收窄、引擎 zip 装载校验和九个插件的构建期获取已上线；逐插件沙箱、插件安全模式、Ed25519 发布签名链、Keystore SecretStore 等不能据此宣称完成。已运行边界和残余风险以 §8 为准。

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
| **Origin/Host 围栏** | `trustedHosts = ["127.0.0.1:<port>", "[::1]:<port>"]`；Connection 检查 Host/Origin，拒绝 `localhost`（其他 App 可用 WebView 伪装 `localhost` → 不放行，除非用户在「局域网访问」显式开启）。**D-11 局域网访问（正式功能）**：用户显式开启后，`trustedHosts` 只追加**所选局域网 IP**:`<port>`（不开通配、不加 `0.0.0.0`），token 强制且不可关闭 | PRD §5.1、§6.4 FR-UI-9（D-11） |
| **无 TLS 但不出机** | 明文 HTTP 仅在回环上，永远不出网卡；不提供 `--public-url`；「局域网访问」为**默认关闭**的设置开关（D-11 提升为正式功能，release 包可用），开启时强制展示风险披露并要求自选 IP + 固定 token；关闭即回退全回环口径 | PRD §5.1、§6.4 FR-UI-9（D-11） |
| **局域网暴露面（D-11 新增控制）** | 开启 LAN 访问时四件事必须同时成立：① 引擎 `--host <所选IP>`（非通配）；② NSC 为该 IP 加明文豁免（仅该 IP）；③ WebView CSP `connect-src`/`frame-src` 放行该 origin（其余不变）；④ UI 展示风险披露 + 固定 token。**token 强制**：无 token 的 LAN 请求一律 401/403，且 token 不因 LAN 开启而放宽存活期 | PRD §6.4 FR-UI-9；红队用例 SEC-7 |
| **token 存活期** | token 与引擎进程同生命周期（进程重启即失效）；不写日志、不进诊断报告；壳经控制通道取 token，不持久化 | PRD §5.1 |
| **失败限流** | 5 次/分钟封禁本进程内该来源（红队用例见 §6） | PRD §10.1 R-6 |

明文 HTTP 绑非回环时上游打 warning；回环不受影响（侦察 §2）。

**D-11 下的明文边界**：Android 9（API 28）起 `usesCleartextTraffic` 默认禁用，本应用覆盖 Android 14+（D-11，minSdk 34），因此回环 HTTP/WS 不能依赖系统默认放行。探针实测可走 HTTP 依赖其 Manifest 显式 `usesCleartextTraffic="true"`（仅探针取值，不是产品配置）；正式壳不得照抄成全局放行，应使用受控的 Network Security Config 最小范围（仅所需 loopback；**D-11 LAN 访问开启时为所选局域网 IP 单独加一条明文豁免条目**，关闭后条目移除）并在 Android 14+ 实测。此为 M1 T107/T104 的实现约束，当前未实现。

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
| SEC-4 | WebView 内核过低（例：Android 14+ 设备未更新 WebView，内核仍低于 120；API 级别高不等于内核新） | 降级提示页，不白屏死循环；不得因 D-11 minSdk 34 删除 | FR-UI-10 |
| SEC-5 | 篡改 engine.zip（sha256/签名不符） | 拒绝安装、不切换 `current` | FR-UPG-2 |
| SEC-6 | 注入恶意 Web-only 插件（XSS 尝试调原生桥） | 无 `@JavascriptInterface` 可打；`dshdroid://` 白名单外跳转被拦 | §3、FR-UI-6 |
| SEC-7 | 引擎重启后旧 token | 失效，WebView 重新加载新签名入口 URL，不残留旧 token | FR-ENG-4 |
| SEC-8 | 升级探针失败 | 自动回滚，旧版本继续可用 | FR-UPG-3 |
| SEC-9 | **D-11 LAN 访问开启后**：同 Wi-Fi 的 PC 用 `curl http://<手机IP>:<port>` 无 token | 401/403 拒绝；带 token 可访问官方界面；**关闭开关后 PC 不可达、回环一切正常**；trustedHosts 中无通配条目 | FR-UI-9（D-11） |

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

---

## 8. 已实现边界与供应链快照（t80–t88，2026-12-27）

### 8.1 信任边界：所有插件仍在同一个应用 uid 内

- `EngineService`、官方 Web 引擎、九个预装插件、用户在 dsh-market 安装的第三方插件以及它们的 Node 子进程处于同一 Android 应用沙箱（设备上应用 uid 为 `u0_a177`）。原生启动器 `libbili_node.so` 不是提权或隔离层，只是 APK 自带 `libnode.so` 的另一个可执行入口；调用者仍受 SELinux 应用域与文件权限约束。
- 因此预装/市场插件与 DSH 本身具有同等信任级别：可读应用私有文件（含 DSH profile 中持久化的账号/配置）、可访问回环 HTTP 服务、可拉起 Node 子进程。**当前没有逐插件沙箱、最小权限清单、安全模式或自动恶意插件拦截**。dsh-market 的安装确认/静态扫描是产品提示，不等于强制隔离；本快照不声明 SEC-6 已全通过。
- WebView 不因本次交付新增通用 `@JavascriptInterface`。OAuth overlay 的 CSP 例外只服务官方授权流程；后续若改授权源或加入新的回环端点，需重新做源白名单与重定向审查。

### 8.2 供应链：默认九包是构建时解析的种子，不是密封锁版清单

- 默认九个 npm 包由 `android/ci/preinstall-plugins.mjs` 在**每次打包时在线读取 registry**，用捆绑 DSH 的 peer 范围从 `latest` 选兼容版本；t88 实际得到 PRD §0.1 的版本表。获取时用 `pnpm --save-exact --ignore-scripts`，并以 pnpm lockfile/integrity 校验传输内容；这降低默认安装阶段执行第三方 lifecycle 的风险，但不证明包本身可信，也不等于完整可复现构建。
- 产物 `android/build/preinstalled-plugins.json` 是审计快照，`android/build/preinstalled-plugins.log` 是构建证据；它们不随文档入库，不应写入账号/registry 凭据。重新构建可得到不同版本；若要发布可追溯制品，仍需离线锁版、tarball 审计、SBOM/签名与复现验证（规划项）。
- 设备运行时安装的插件默认不经过构建期清单：由市场在用户确认后调用 pnpm，生命周期脚本策略由 pnpm/市场配置决定；不能把 `--ignore-scripts` 的保护推广到所有运行时安装。t88 仅以 `dsh-plugin-save-token@2.4.1` 验证了安装/加载/卸载链路，验收后已从设备 profile 移除；该类第三方包默认视为不受信代码。
- 常规插件从 npm registry 获取；没有随 APK 分发系统 `git`，所以依赖 git 的 GitHub 规格并非已支持路径，不能为了绕过而向用户目录或系统目录写入工具。原生模块/`node-gyp` 编译也没有安卓端验证。

### 8.3 出厂引擎与预加载的完整性边界

- APK 的 `assets/engine/engine.zip` 是出厂来源；`EngineInstaller` 做条目/哈希校验后解到按 zip sha256 前 16 位命名的私有目录。该机制是首装一致性校验，不等于已经实现 M3 的发布签名、远端 OTA、防回滚或密钥轮换；文档不宣称 Ed25519 清单已生效。
- 预加载 `android-env.cjs` 在插件之前设置环境。`BILLION_CONTEXT_NODE`、`NODE`、`DSH_DESKTOP_NODE_EXECUTABLE` 均指向 APK `nativeLibraryDir/libbili_node.so`；pnpm 入口固定为出厂 payload 的 `node_modules/pnpm/bin/pnpm.mjs`。`PATH` 只把同一 nativeLibraryDir 放前面，不增加可写目录到搜索路径。
- `process.execPath`/`process.argv[1]` 被校正到 runner 与 app 私有 payload 的 `bin/dsh`，`globalThis.__dshaAndroidCliOptions.packageManager` 使用固定命令与参数数组。第三方插件仍可在同一 Node runtime 内执行任意 JS，这些设置是可用性接线，不是命令白名单；任何把它们指向用户可控可执行文件的修改都应按代码执行漏洞处理。
- `DSH_HOME` 的 `HOME/TMPDIR/TEMP/TMP/os.tmpdir()` 映射到 app 私有 `files/dsh-home`（临时目录 0700），避免第三方插件写入用户共享目录或不可写 `/tmp`。本轮操作红线同样适用：不针对宿主 `C:\Users\ishan\.dsh` 跑脚本/写文件。

### 8.4 本地网络面与凭据

- 官方 dsh Web 入口仍由临时 token 保护并仅通过回环入口 URL 加载。billion-context 启动后另有 `127.0.0.1:18787` 的 ACP/代理本地面；它是插件自身功能，不是 dsh Web 端口，也不属于应用层的局域网访问功能。目前没有为这些插件端口新增独立防火墙或将其暴露到局域网的配置，后续开放局域网应重新评审。
- 官方 DeepSeek 登录在真机 WebView 中完成，登录态由应用私有 profile 保存；本次没有把账号密码、cookie、设备启动 token 写入仓库文档或构建脚本。验收截图/日志含账号标识与临时入口 token，应留在本机构建目录，不应原样提交到公开仓库或外发。
- 本轮文档修改只写仓库内 `docs/` 与项目看板；未为交付功能清理、重写或批量迁移用户目录下的任何 `.dsh` 数据。若用户设备/桌面状态需要变更，应走明确、可审计、可回滚的专门操作。

### 8.5 本轮验证能支持的安全结论

- 能支持：上述预加载、runner 与 pnpm 接线在真机确实运行；九个默认包可从出厂 payload 被识别并激活；billion-context 不再因找不到 Node 入口降级；官方登录与市场内单包安装/热加载可工作；临时验收包可从运行时 profile 完整移除。
- 不能支持：所有插件绝对可信、插件间隔离、任意第三方包都能安装、GitHub/native 插件支持、全机型/长时间稳定、正式发布签名/OTA、渗透或漏洞扫描结论。后续测试应围绕恶意外挂插件、替换 payload 的篡改、失效 token、卸载残留、升级回滚与版本锁审计补齐。
