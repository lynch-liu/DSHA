# 壳 UI 2.0：设置页重做 + 手机能力页 + App 经验记忆（2026-12-30）

## 意图与用户诉求（用户 m02595）
- 设置界面「非常杂乱」，主页顶部「三个大按钮」碍眼；对比 DSH-Android（github.com/jackwener/DSH-Android）设置里的「手机权限」页——干净的原生样式设计，要求对齐。
- 功能缺口：DSH-Android 设置有「能力」页管理手机能力（文件、应用、屏幕操作、系统设置、通知等单独开关）；有 App 经验记忆（方便 Agent 操作手机时调用记忆少走弯路）。
- 优先级：**先出一个外观打磨好、可直接安装的 APK**。真机自动化通知问题暂缓（用户 m02528）。

## 目标
1. 设置页按 DSH-Android 风格重做：首页＝分组卡片索引（每组一张卡：图标位/标题/一行说明/右侧箭头），点进＝独立子页；子页行样式＝左标题+说明、右侧 Switch 或状态点（绿=开/已授权，灰=关）。
2. MainActivity 移除顶部三个大按钮（引擎管理/自检/悬浮球开关）；引擎管理与自检入口已在设置页（保留跳转），悬浮球开关进设置页「Shizuku·ADB」或「权限」子页。
3. 新增「手机能力」页：五组开关（文件/应用/屏幕操作/系统设置/通知），SharedPreferences 持久化，CapabilityTools.dispatch 前置门禁（组关 → ToolResult ok:false + error.code=capability_disabled + 明确 message）。
4. App 经验记忆 v1：原生管理页（App 列表 + 每包笔记编辑），JSON 存储（filesDir/app-notes.json），ControlChannel 暴露 GET/PUT /app-notes（供 web-app 后续拉取）；引擎侧 prompt 注入为下一批（不动 engine.zip）。

## 非目标
- 不动 engine.zip / web-app 前端（引擎侧注入、web 设置页不在本批）。
- 自动化通知真机复验（用户暂缓）。
- 虚拟屏/Root 三态等 DSH-Android 高级能力（后续批次）。

## 约束
- 沿用纯代码构建 UI（无 res/layout，与 SettingsActivity/EngineManagementScreen 同风格同色系：底 0xFF0E1116、卡片 0xFF161B22、行文 0xFFC6CEDA、标题 0xFF8FB8FF）。
- 无障碍：触控目标 ≥48dp，开关 contentDescription=行标签。
- 不破坏既有深链契约（dshdroid://settings、EXTRA_SHOW_ENGINE_PAGE/DOCTOR）。
- 构建口径：build.ps1 -Arm64Only -CompletePayload；kotlinc src+test 全量绿。

## 实现分工（团队 dsha-shell-ui-2.0）
- capability-engineer：CapabilityStore.kt（SP 分组开关 + 默认全开）+ CapabilityTools.dispatch 门禁 + ControlChannel app-notes 端点（GET/PUT，JSON 校验）。
- shell-ui-engineer：SettingsActivity 重做（索引→子页，六个分组：权限/手机能力/Shizuku·ADB/引擎/自动化/诊断）+ MainActivity 去三按钮 + 能力页 UI 接 CapabilityStore + App 经验记忆 UI 接端点；随后 build.ps1 出可安装 APK + 证据。

## 附录：app-notes 端点契约（t60 落地，队长批准口径）
> 设计决策（2026-12-30 队长批准）：ControlChannel 控制管道为 engine→app 单向（native dup2 ctrlWrite 到 fd2），无法承载请求-响应；仓库内也无任何 HTTP 服务。原 spec「ControlChannel 暴露 GET/PUT /app-notes」落地为：壳进程自持的回环 HTTP 服务，web-app 可直接 fetch，无需动 engine.zip。

### 端点
- 地址：`http://127.0.0.1:48731/app-notes?token=<token>`
  - 固定端口 48731；被占时退回随机回环端口（实际端口见 logcat tag ControlChannel 的 "app-notes endpoint listening" 行；`ControlChannel.appNotesEndpoint()` 返回完整地址）。
  - 仅绑 127.0.0.1（不出回环）；明文（与引擎入口同域，network_security_config 已放行回环）。
- token：与引擎入口 URL（android/host/listen 的 entryUrl）同源，从 entryUrl 的 `?token=` 解析；GET/PUT 均需携带。
- fail-closed：token 未捕获（引擎未起）→ 503 `{"error":"engine not up yet"}`；带错 token → 401 `{"error":"bad token"}`。
- 存储：filesDir/app-notes.json（应用私有目录，MODE_PRIVATE），原子写（.tmp + rename）；损坏文件按空记忆处理并告警，不打死启动。

### v1 JSON 契约（t5 web-app 记忆页按此消费）
```json
{
  "com.example.app": { "note": "需要横屏启动", "updatedAt": 1735000000000 }
}
```
- 顶层必须是 JSON 对象，键 = 包名；
- 每个应用条目必须是对象；`note` 必填且必须是字符串；`updatedAt` 可选，必须是数字（epoch ms）；
- v1 只存 note + updatedAt 两键，其余键在校验时丢弃（契约稳定优先）。

### 端点行为
- `GET /app-notes?token=` → 200 `application/json; charset=utf-8`，返回当前记忆 JSON（文件缺失返回 `{}`）。
- `PUT /app-notes?token=`，body = 契约 JSON → 200 `{"ok":true}`（校验通过，原子落盘）；结构不符 → 400 `{"error":"<明确 message>"}`（如 "entry 'x' is missing the string field 'note'"、"body is not valid JSON: ..."），不落盘。
- 其他路径 → 404；其他方法（POST/DELETE 等）→ 405。
