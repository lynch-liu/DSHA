# S-1 最终形态判定（t23）— 设备内完整引擎 × WebView 真实首屏

日期：2026-12-23 · 设备：emulator-5556（API 37.2 / WebView 149）· 执行：host2
工具：`repo/spike/tools/s1-apk-form/`（build.ps1 / run-capture.ps1 / cdp.mjs / Manifest / NSC / MainActivity）。
载荷：t10 apk-embed（`out/t10/apk-embed-dual/`：engine.zip 24.1MB/3260 条目 + lib/{arm64-v8a,x86_64}/{libnode.so,libc++_shared.so}）+ closure-extra.zip（文件级闭包增量，见结论 3）+ 进程内桥 `libnode-runner-bridge.so`（arm64/x86_64 双 ABI）。

## 结论（先行）

**S-1 最终 APK 形态：Go。** 真实 DSH 引擎（同一份 dsh-src 闭包）在 APK 内启动于设备私有目录，WebView 打开**真实产品首屏**（非错误边界页），核心交互（会话列表加载 + 会话创建）端到端走通，console error=0。**开发桥口径（t19）不再是结论上限。**

## 关键工程结论（都是实测逼出来的）

1. **进程内托管取代 exec 型 runner（SELinux 实测定案）**：app 域 `u:r:untrusted_app_34` 对 app_data_file **denied `execute_no_trans`**——shebang 脚本（m00915）与直接 exec runner ELF（m00954）都被拒，`forkAndExec` 抛 `error=13, Permission denied`；run-as 域能 exec 但仅调试口径。**从 app 私有目录 exec 任何引擎二进制在此域下不可能**。解法：引擎改为**进程内托管**——`native/engine-bridge.c` 编译为 `libnode-runner-bridge.so` 进 APK `lib/`（jniLibs 属 apk_data_file，app 可 dlopen），`System.loadLibrary` 后在专用守护线程调 `node::Start`（DT_NEEDED libnode/libc++_shared 由 dlopen 自动拉起），`DSH_RUNNER_*`/`DSH_HOME` 由 bridge 内 `setenv` 设置（node 的 process.env 从 C environ 继承），`System.setOut/setErr` 重定向到 engine.log 供 token URL 抓取。t17 的 exec 型 runner 保留给 run-as/manual 调试口径。
2. **node::Start 的 argv 契约**：argv[0]=可执行名、argv[1]=脚本、其余为 app 参数。桥若直接传 `[脚本, ...]`，`process.argv.slice(2)` 会把 `--profile` 吃掉 → dsh CLI 报 usage 错 rc=9（实测 m01116）。桥在 C 侧补一个合成 argv[0]（`"node"`）后 CLI 正常解析。另：host preparation 会 `requireBuiltin('internal/modules/esm/loader')`，desktop 的原生 addon 无限制 require，Android shim 按 `process.execArgv` 门禁——桥必须在 argv[1] 位置放 `--expose-internals`（node 把它归入 execArgv），否则 `dsh: host preparation failed: internal module internal/modules/esm/loader requires --expose-internals`（m01560）。
3. **入口与闭包两个坑（实测）**：① 引擎入口必须是 `node_modules/@deepseek-ai/dsh/lib/bin.js`（installed-bin，带 `import.meta.main` 分派守卫）；`bin/dsh.mjs` 只是 re-export，作为进程入口时守卫为假、CLI 根本不跑（rc=0 静默退出，m01268）。② t10 的 engine.zip 闭包**不完整且局部损坏**：缺 23 个 `@deepseek-ai` 包（`cordis-plugin-group` 被 dsh-app-boot 顶层 import，缺它直接 `ERR_MODULE_NOT_FOUND`，m01281），且已有包内部缺文件（`yaml/dist/compose/composer.js` 缺失 → `Cannot find module './compose/composer.js'`，m01431）。修法：closure-extra 改为**文件级增量**——以 t17 runner staging 树（实测在设备上跑通过的真闭包）为基准，携带 t10 缺失的每个文件，仅剪掉设备永不加载的平台载荷（libreoffice-kit-win32-x64、node-addon-system-darwin/linux-*、sherpa-onnx-win-x64 等，~60MB）保住 APK 体积。
4. aapt2 -A 与 Compress-Archive 在 Windows 上都把 asset/zip entry 名写成反斜杠（`assets/engine\engine.zip`、`node_modules\@deepseek-ai\…`），设备端 `AssetManager.open`/`ZipInputStream` 按字面文件名解 → 找不到/解不出目录结构。构建脚本对 APK 内 entry 与 closure-extra.zip 内 entry 统一改写为正斜杠（.so/.zip 存 store 模式）。
5. **ABI 卡点（实测）**：emulator-5556 是 **x86_64** 设备——PackageManager 只解压 `lib/x86_64`，arm64 jniLibs 被忽略（`dlopen failed: library "libnode-runner-bridge.so" not found`，m01019）。桥必须按 **x86_64** 编译并链 t10 的 `lib/x86_64/libnode.so`。且 x86_64 libnode 同样导入 `__android_log_print`（liblog 不在 DT_NEEDED）→ 必须为 x86_64 编译 portable logshim（`r4-runner/src/logshim.c`）并列入桥 DT_NEEDED，否则 `cannot locate symbol "__android_log_print"`（m01080）。arm64 变体同法编译，供真机。
6. **日志可见性（实测）**：`System.setOut/setErr` 只改 Java PrintStream，node 写的是 fd 1/2——进程内托管下 node 的输出必须靠桥内 `dup2(engine.log)` 才能被轮询抓到（m01386 首次拿到 node 真实报错：`ERR_MODULE_NOT_FOUND @deepseek-ai/cordis-plugin-group`，即闭包缺口的直接证据）。**失败路径注意**：node 未捕获异常走 exit() 时会连带杀死整个 app 进程（`F libc: FORTIFY: pthread_mutex_lock called on a destroyed mutex` → WINDOW DIED，m01351）——进程内托管的失败是 fail-loud 整进程退出，不是子进程退出。
7. **原生插件闭包缺口（实测）**：`cordis-plugin-loader` 顶层加载 `node-addon-require-builtin`，其 custom-loader 按平台可选包解析（`node-addon-require-builtin-<platform>`），published prebuild 只覆盖 darwin/linux/win32——**Android 无发布 prebuild**，设备内直接 `MODULE_NOT_FOUND: .../build/napi/napi-v9-android-x64/require_builtin.node`（m01472）。修法沿用 t17 在 arm64 上的 spike shim（`node-addon-require-builtin-android-arm64/index.cjs`，JS 实现同 API 面，保 `--expose-internals` 安全语义），为 android-x64 生成同型 twin 进 closure-extra。**这是平台缺口不是引擎 mock；真 prebuild 属 t102 出包脚本范围。**

## 验收实测

（t48 回填，只引仓内原始件；未采集处如实标缺口。）

- **① 设备内 node 版本 + dist 200**：node **v24.22.3**（`00-run-capture.md:29`「真 libnode v24.22.3」，进程内 fork 于 app 主进程 pid 21240，`engine-proc.txt`）；dist 资源全部 **200**：`/assets/index-C_bn-9UN.js` 200 (132,586B) · `/assets/index-kOaPdgKf.css` 200 · 插件包 200 (1.98MB + 890KB) · `/api/session/list` 200（`00-run-capture.md:37`）。
- **② 首屏 DOM + console error**：首屏为**真实产品 DOM**（非错误边界页）——「Workspaces / Into the Unknown / Preview / Choose workspace / Standard mode / Choose a workspace to start…」（`00-run-capture.md:38`；`10-session-stdout.txt` rootText 同文）；**consoleErrors=0 · exceptions=0 · loadingFailed=0**（`00-run-capture.md:33`；交互序列 interact5 同口径 `10-interaction.md:6`）。
- **③ session create**：**New Session 点击走通**——按钮进入可视区（x=140,y=85）→ JS click → 状态切回工作区选择态（`10-newbtn-stdout.txt`、`10-click-stdout.txt`「clicked New Session」）；会话列表域 `/api/session/list` 200 且 DOM 渲染「No sessions yet」（`00-run-capture.md:37`、`10-interaction.md:13`）。**未采集**：完整建会话（选工作区 → 会话记录落库）未在捕获内走通——「Choose workspace」仅拉起系统 photo picker（`10-interaction.md:14`），会话记录创建结果无原始件。**缺口＝workspace 选择 → session 记录的端到端证据**。

## 证据缺口登记（t48，只登记不改结论文本）

1. **`09-apkform-peek-cdp-events.jsonl` = 0 B**（实测文件大小）：peek 探针未捕获任何 CDP 事件，该件无证据效力，引用时须注明。
2. **`10-apkform-interact-{click,drawer,newbtn,session,workspace}-cdp-events.jsonl` 各 294 B**，内容仅一条 `Runtime.executionContextCreated`（实测）：交互结论**靠 stdout**（`10-interaction.md:4` 已声明）——即上述五件的结论效力在对应 `10-*-stdout.txt`，CDP 事件流件只证明执行上下文建立，不承载交互结论。
3. **出包再现性**：本 README L5 引用的载荷目录 `C:\LOCAL\DSHA\out\t10\` **现已不存在**（实测 `Test-Path`=false）⇒ 出包再现依赖未跟踪件。替代路径：`repo/spike/tools/s1-apk-form/build/aligned.apk` = **491,600,866 B**（实测）——但 build 目录同样未跟踪；复现所需输入（engine.zip 24.1MB/3260 条目 + closure-extra.zip + 双 ABI libnode.so/libc++_shared.so + 桥 .so）无入库副本，**出包不可从本仓单端复现**，登记为缺口。
