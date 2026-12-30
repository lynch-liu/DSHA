# QA-T4 交接：emulator 设备驱动（repo/qa/engine/src/drivers/emulator.mjs）

写域：repo/qa/engine/（引擎扩展 + 驱动注册）。spec 用例零改动。

## 交付内容

- `src/drivers/emulator.mjs`：真实 adb 驱动，零依赖（Node ≥18），注册为 `--device emulator`（`src/drivers/registry.mjs`）。CLI 新增 `--serial`（缺省取唯一 `emulator-*`，多台时报错要求显式）。
- 引擎侧两处小改（`src/cli.mjs`）：assert 分支 `await` 驱动的 `evaluateAssert`（emulator 断言含 CDP 异步求值）并纳入步骤超时；`--serial` 透传。
- 验证：`qa run --spec specs/ui/ui-settings-001.yml --device emulator` 端到端跑通——**应用未装时如实 FAIL（exit 1）**，s4 截图真实产出（screencap）。mock 全绿回归不变（exit 0）。

## 驱动实现口径（§6 双通道）

- **功能面**：`uiautomator dump /dev/tty` 解析节点（正则零依赖）→ activity（dumpsys mResumedActivity）、行数（clickable LinearLayout 含非空 TextView，Button 排除 → index 页 7 行）、页面文本（标题/权限区/引擎区/诊断区判据）、tap（resource-id → text 精确 → text 包含，中心点 input tap）。
- **像素面**：`adb exec-out screencap -p` 直出 PNG（s4 类 shot）。
- **CDP（WebView）**：`adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>` → HTTP /json 发现页面 → 自带 WS 客户端（零依赖）做 `Runtime.evaluate`（同步 eval，规避 t65 记录的 awaitPromise 空响应坑，失败重试一次）；`Log.enable` + `Runtime.consoleAPICalled` 统计 console error（`console_errors` 断言）。
- **插件树（FR-ENG-2）**：`run-as com.dsh.shell ls files/engine-*/files/dsh-home/profiles/dsh-mobile/node_modules`（t25/t65 口径），与 `android/build/preinstalled-plugins.json` 清单求交集 → `plugin_count` / `plugin_*_present`；`cordis.patch.yml` 同路径 ls → `profile_cordis_patch_present` / `user_state_preserved`。
- **RPC 鉴权流（flow）**：logcat 取 `entryUrl`（§6 端口轮换口径）→ `adb forward tcp:0 tcp:<port>` → GET entryUrl 取 set-cookie → POST `/api/<api>` → `cookie_set` / `rpc_status`。
- **R7**：驱动不含任何 pm clear / 数据清除类 action（onb L5 真机专属仍待 real 驱动）。

## 契约适配（引擎接口不变，驱动侧适配）

README「阶段 1 接口」冻结为 `applyAction(params)` / `evaluateAssert(expect)`——emulator 按 params 形状派发 action（deep_link / engine_listening+flow / activity|package / resource_id|text+settle_ms / text 各互斥），无需改契约。

## 如实上报的口径差异（待 spec-writer / 队长裁决）

1. **plugin_count 不一致**：spec eng-plugins-001 期望 9；现行 `android/build/preinstalled-plugins.json`（2026-12-30 生成，dshRuntime 0.4.0-rc.1）= 8 预装 + 4 内置 = 12。驱动按 manifest 实测交集计数（当前 12）→ 该断言在装机后大概率 FAIL，属 spec 与构建产物脱节，需 spec-writer 对齐（改 12 或改口径）。
2. **permission_summary_present**：index 页无 tvPermissionSummary（该节点仅 permissions 子页），驱动按「index 页权限区条目（权限/Permissions 行）在位」测量；s3 若按字面 tvPermissionSummary 口径则永远 FAIL——建议 spec-writer 明确口径。
3. **api 端点段数**：spec `api: plugins` → POST /api/plugins（单段）；t65 记录 client-connection 要求两段 `<service>/<method>`（单段可能 404）。驱动按 spec 原样发；若联调 404，属 spec 口径问题（改两段或引擎加映射），不静默改判。
4. **emulator 未装 com.dsh.shell**：`adb devices` 有 emulator-5554（AVD dsh_x86_64，API35），但 pm list 无 dsh 包；**装机是队长执行域（R10）**。装机后本驱动可直接复跑 5 条 emulator 用例（ui-settings/ui-web/eng-plugins/entry-web/entry-native）。

## 装机提示（供队长）

- emulator 启动须先 `$env:ANDROID_AVD_HOME = "$env:USERPROFILE\.android\avd"`（本机 ANDROID_SDK_HOME 指向 SDK 根会让 emulator 找不到 AVD）。
- 真机 192.168.31.157:38479 已装 com.dsh.shell（无线 adb）；real 驱动（OnePlus 7T Pro，同一套 adb 通道）阶段 1 后续落地。
