# DSHA 测试与质量保障标准（QA-STANDARD.md）v2.0

> 生效日期：2027-01-02（同步对齐 [`PRD.md`](PRD.md) v3.2）
> 本文件定义 DSHA 面向正规 Android App 开发的**测试金字塔、ADB 前置授权规范、L4 双模式真机冒烟、多设备矩阵与旧 YAML 体系退役路线**。

---

## 1. 为什么改造现有 QA 体系？

旧的 `repo/qa/` 体系（声明式 YAML + 自定义执行引擎 + 追溯矩阵）在约束 AI 诚实汇报（R6）与真机危险操作防护（R7）方面起了积极作用，但对照正规 Android App 工程标准存在三个明显问题：

1. **测试金字塔倒挂**：CI 门禁（`.github/workflows/ci.yml`）过去没有编译 Kotlin、没有跑 `android/test/` 下已有的 15 个 JVM 检查文件，甚至移除了 APK 资产校验（`a781af9`）——**最基础的编译与单测反而没门禁**。
2. **顶层 E2E 过重过脆**：69 条 YAML 用例耦合了大量旧页面文案与自定义断言键（如已移除的 `"engine ready"` 常驻条与旧 7 页菜单），UI 微调就大面积变红。
3. **PRD v3.2 新核心能力存在覆盖盲区**：缺少真实大模型 API 问答验收、ADB 一键授权流、4 分组设置页/弹窗回归、三层全域文件系统安全锁、`Documents` 外置数据卸载恢复、App 经验记忆自动闭环与多 OEM 机型覆盖。

**决策**：**冻结 `repo/qa/specs/` YAML 用例新增，逐步迁移为 Android 行业标准的 JUnit + Espresso / UI Automator。**

---

## 2. Android 标准测试金字塔（从快到慢）

| 层级 | 内容与工具 | 触发时机 | 目标耗时 |
| --- | --- | --- | --- |
| **L0 静态与编译** | Kotlin 编译、Android Lint、`verify-source-gate.mjs`、敏感信息扫描 | 每次 PR / push | < 1 分钟 |
| **L1 单元测试** | **JUnit**（迁移 `android/test/` 现有 15 个测试文件）+ Node `node --test`（`android-env.cjs`、插件桥、补丁工具、Web 设置卡片 `host-check.mjs`） | 每次 PR / push | < 2 分钟 |
| **L2 构建与包体门禁** | 构建 APK + 自动化校验：**全 ABI ELF `e_machine` 校验与无陈旧 ABI 残留**（防 `-Arm64Only` 混入 `x86_64` 或 arm64 误入 x86_64）、V2/V3 签名校验、`engine.zip` SHA-256 与清单校验、资源存在性（`assets/engine/proot/*`、`shizuku.apk`）、体积报告 | 每次合并 `main` / 发版 | 3–15 分钟 |
| **L3 界面与集成测试** | **Espresso**（原生 4 分组设置页/弹窗/权限页/引擎管理页/自动化表单）+ **UI Automator**（跨进程系统弹窗、无障碍树、Shizuku 交互） | 合并 / 每日 Nightly | 5–15 分钟 |
| **L4 真机核心冒烟旅程** | **双模式 14 条核心端到端旅程**（专职测试机 OnePlus 7T Pro，详见第 4 节） | 发版前 / 重大改动 | 15–25 分钟 |

### 保留的 5 条铁律（从旧 R1–R12 精简继承）

1. **诚实报告（原 R6）**：失败就是失败，环境不可用记 `SKIP` 并写明原因，**严禁放宽断言、注释测试或假装通过**。
2. **真机安全（原 R7）**：执行 `pm clear`、卸载或修改系统权限前，必须获得用户确认；若需卸载，必须先备份用户数据并验证压缩包完整性。
3. **缺陷回归（原 R2）**：修复真实 Bug 时，必须同时补一条能复现该 Bug 的回归测试（优先写在 L1 JUnit 或 Node 单测）。
4. **Flaky 隔离（原 R8）**：偶发不稳定的测试需显式标记 `@Ignore` / `quarantine` 并登记原因与修复期限，禁止静默删除。
5. **截图只作辅助证据（原 R3）**：判定必须依靠结构化断言（返回值、状态、XML/DOM 属性、退出码、logcat 零致命异常），截图用于人工视觉复核（检查对齐、边距、裁剪、叠框）。

---

## 3. ADB 自动化测试前置授权规范（一键授权与边界）

在新用户冷启动基础链路验通后，由自动化脚本通过 ADB 一次补齐测试所需的系统权限（免除人工逐项点击），并在 `PermissionActivity` 验证权限状态实时刷新：

```powershell
$pkg = 'com.dsh.shell'
# 1. 运行时权限（通知 / 精确定位 / 后台定位 / 蓝牙 / 通讯录 / 安全设置写权限）
adb -s $serial shell pm grant $pkg android.permission.POST_NOTIFICATIONS
adb -s $serial shell pm grant $pkg android.permission.ACCESS_FINE_LOCATION
adb -s $serial shell pm grant $pkg android.permission.ACCESS_BACKGROUND_LOCATION
adb -s $serial shell pm grant $pkg android.permission.BLUETOOTH_SCAN
adb -s $serial shell pm grant $pkg android.permission.BLUETOOTH_CONNECT
adb -s $serial shell pm grant $pkg android.permission.READ_CONTACTS
adb -s $serial shell pm grant $pkg android.permission.WRITE_SECURE_SETTINGS

# 2. 特殊 AppOps 权限（所有文件访问 / 悬浮窗 / 修改系统设置 / 安装未知应用）
adb -s $serial shell appops set $pkg MANAGE_EXTERNAL_STORAGE allow
adb -s $serial shell appops set $pkg SYSTEM_ALERT_WINDOW allow
adb -s $serial shell appops set $pkg WRITE_SETTINGS allow
adb -s $serial shell appops set $pkg REQUEST_INSTALL_PACKAGES allow

# 3. 电池优化白名单
adb -s $serial shell dumpsys deviceidle whitelist +$pkg

# 4. 通知使用权与无障碍服务（注意：多服务共存时应先读取再追加，避免覆盖其他服务）
adb -s $serial shell cmd notification allow_listener "$pkg/$pkg.DshNotificationListener"
adb -s $serial shell settings put secure enabled_accessibility_services "$pkg/$pkg.DshAccessibilityService"
adb -s $serial shell settings put secure accessibility_enabled 1
```

- **Shizuku 诚实边界**：ADB 可检测 `moe.shizuku.privileged.api` 服务并拉起 Shizuku 服务端，但**客户端单应用授权弹窗受 Shizuku 安全模型保护**，无法由 `pm grant` 替代；需首次点一次允许，或在 L3/L4 UI Automator 流程中显式处理弹窗并记录状态。
- **权限回收与恢复**：在专职测试机上做“未授权降级提示”测试时，可临时 `pm revoke` 或 `appops set ... default` 验证引导文案不崩溃，测完按上述命令补回。

---

## 4. L4 真机冒烟双模式与完整旅程（14 条 · 对齐 PRD v3.2）

### 4.1 双模式执行协议（专职测试机标准流程）

在专职测试机（如 OnePlus 7T Pro）上执行大版本验收时，采用**「备份快照 → 全新安装验证 → 还原配置验证」**双模式：

1. **快照备份（若机内已有配置）**：通过 `run-as com.dsh.shell tar -czf -`（使用二进制安全重定向 `cmd.exe /c`）将 `files/dsh-home`（排除 `tmp`/`bin`/`rootfs`/缓存）、`files/engine-loopback-port`、`shared_prefs`、`app_webview` 备份至仓库外 `C:\LOCAL\DSHA\private\`，并用 `tar -tzf` 校验关键文件存在后方可卸载。
2. **洁净全新安装态（模拟新用户）**：卸载旧包 → 安装正式工程签名 APK → 走完冷启动、隐藏 `"engine ready"` 横幅、4 分组原生设置与弹窗、ADB 一键授权与核心冒烟。
3. **配置恢复态（验证老用户保活）**：停止应用 → 保留新 `files/engine-*` 与 `files/dsh-home/{bin,rootfs}`，将备份包流式还原 → 重启并确认历史会话、主题、登录状态及配置正常加载、零崩溃。

### 4.2 核心真机冒烟旅程清单（L4-1 至 L4-14）

| 编号 | 旅程与断言要点 | 对应 PRD | 当前状态 |
| --- | --- | --- | --- |
| **L4-1** | 全新安装冷启动 → 引擎解压 → 监听就绪 → WebView 首屏渲染（非黑屏、非零高度、正常态无 `"engine ready"` 横幅） | `G1` / `FR-ONB-1` / `FR-UI-1` | 必测 |
| **L4-2** | 官方 DeepSeek 登录流（含 LAN 回环中继模式）与重开保活 | `G7` / `FR-UI-9` | 必测 |
| **L4-3** | **真实大模型 API 问答闭环**：使用仓库外安全提供的 API Key（**严禁写入仓库或日志**）新建会话 → 发送测试问题 → 收到完整有效回复 → 重启后会话持久化不丢 | `G1` / `G2` | 新增必测 |
| **L4-4** | `CapabilityHub` 18 个核心工具调用（`device_status`、`file_read`/`list`/`write`、`screen_read`/`screen_tap`）+ 待交付 **`FR-CAP-8` `screen_type` 中文输入与手势** | `G3` / `FR-CAP-1..8` | 必测/待补新能力 |
| **L4-5** | Shizuku / LocalAdb 通道就绪态与未就绪态降级提示（含 ADB 前置授权验证） | `G3` / `FR-SHK-1..4` | 必测 |
| **L4-6** | Android 14+ 后台虚拟屏启动、静音台账与空闲释放 | `FR-CAP-4` | 必测 |
| **L4-7** | 社区插件市场安装、热加载、主题/皮肤切换与卸载无残留（含 8 个预装 npm 插件与 4 个内置插件核验） | `G2` / `FR-ENG-2..4` | 必测 |
| **L4-8** | 引擎 OTA 检查更新、Ed25519 签名验伪拒绝、升级成功与手动/自动回滚 | `G5` / `G6` / `FR-UPG-1..8` | 必测 |
| **L4-9** | `linker64` 穿墙与 `proot` 基础调用（含真实 `untrusted_app` UID 下的 `ptrace` 边界验证） | `FR-EXEC-1` / `FR-PROOT-1..2` / `O-3` | 边界待补测 |
| **L4-10** | 自动化规则（定时/充电）触发、静默防打扰（不刷屏通知）与 Agent 动作腿同源鉴权 | `G4` / `FR-AUTO-1..8` | 必测 |
| **L4-11** | **UI 精简、4 分组原生设置与弹窗回归**：首页 4 入口（权限与控制 / 引擎与连接 / 自动化 / App 经验记忆）、子页对齐无双层框线、LAN / 上次失败 / 笔记编辑弹窗正常弹出并可关闭、Web 设置卡片样式整齐 | `FR-UI-1` / `FR-UI-3` / `FR-UI-12` | 新增必测（补盲区 #1） |
| **L4-12** | **三层全域文件系统控制与安全锁**：`/sdcard` 读写、跨应用可访问目录（Shizuku 桥）、工作区外删改强制弹二次确认、修改前自动生成可回滚备份 | `G9` / `FR-FS-1..4` | 随功能交付同步上线（补盲区 #2） |
| **L4-13** | **`Documents` 外置数据与卸载重装恢复**：验证 `.dsh` 及并列同级插件目录（如 `.dsh-wallpaper-engine`）在覆盖/卸载重装后完整保留，未授 `MANAGE_EXTERNAL_STORAGE` 时平滑回退沙盒 | `FR-DATA-1` / `FR-DATA-2` | 随功能交付同步上线（补盲区 #3） |
| **L4-14** | **App 经验记忆自动闭环**：进入目标 App 自动注入对应笔记与 `APP.md` → 任务完成自动记录有效路径与踩坑陷阱 → 原生页可见且可编辑 | `FR-UI-11` | 随功能交付同步上线（补盲区 #4） |

> 注：所有真实 API Key、登录凭据与设备快照备份必须严格保存在仓库外（如 `C:\LOCAL\DSHA\private\` 或环境变量），测试报告与截图不得泄露任何明文凭据。

---

## 5. 多设备测试矩阵（覆盖 PRD `O-6`）

| 设备 | 系统 / ROM | 角色 | 测试重点 |
| --- | --- | --- | --- |
| **OnePlus 7T Pro**（`HD1911` / `d25353bb`） | LineageOS 24 / API 37（`arm64-v8a`） | **专职测试机（主基线）** | L4 全量 14 条旅程、双模式全新安装 + 备份恢复、ADB 一键授权 |
| **Android 模拟器（`x86_64`）** | API 35 | CI / 快速冒烟 | ABI 匹配、非真机基础链路回归（需先补 `x86_64` `libbili_node.so` 口径） |
| **OPPO Find N3**（规划中） | ColorOS | **主力机 / OEM 兼容性验证机** | **未经用户明确要求不连接/不安装**；后续用于验证 ColorOS 后台保活、`MANAGE_EXTERNAL_STORAGE` / `Documents` 外部存储限制、`linker64` 策略差异与折叠屏大屏布局 |

---

## 6. 新功能“同步补测”门禁与旧 `qa/` 退役规则

1. **同步补测（Definition of Done）**：此后每一项合入的 PRD 功能或 Bug 修复，必须同时附带对应的 L1/L2 测试（涉及 UI/系统交互时同步补 L3/L4 检查项），否则不算完成。
2. **冻结旧 YAML**：不再向 `repo/qa/specs/` 添加新 `.yml` 文件，不再向 `qa/engine/src/drivers/` 扩展新的自定义断言键。
3. **分批退役**：每当一条 L4 核心旅程在 JUnit / Espresso / UI Automator 中稳定跑绿，即归档对应旧 YAML，最终完整退休自定义 YAML 引擎。
