# QA-T5b 交接：RPC 两段式修复（驱动侧）

- 任务：t8 [qa-t5b] QA-T5b RPC 两段式修复（驱动侧），attempt `cf470ab1-63f5-4630-84c5-924686446a49`
- 写域：`repo/qa/engine/src/drivers/emulator.mjs`（RPC 流部分 + 两处测量修正）
- 上游依赖：QA-T4c（t7）口径修订已合入 spec（`api: pluginInventory/list` + `rpc_envelope: client-request`）；QA-T5（t5）真机驱动已交付

## 改动清单（emulator.mjs）

1. **RPC 流两段式（核心）**：`rpcFlow()` 改为 `GET /?token=<entryUrl query token>` → `Set-Cookie` → 带 Cookie `POST /api/<service>/<method>`。
   - `state.apiPath` 承载 `api: pluginInventory/list`；POST 前校验 `/^[a-z0-9-]+\/[a-z0-9-]+$/i`，单段路径（如旧口径 `api: plugins`）直接报「必然 404」错误，不再发请求。
   - GET /api/* 回落静态层 404 属设计行为：驱动不再用 GET 探测，只走 POST 段。
2. **信封构造 `buildClientRequestEnvelope(apiPath)`（exported）**：`{"type":"client-request","rpcId":"<uuid>","method":"<svc>/<method>","payload":{"args":{}}}`——payload 恰为单个 args 平面对象（T69 README:128），rpcId 每次随机 UUID。
3. **`parseForwardPort`（exported）**：正则放宽为 `/^(?:tcp:(\d+)\s+tcp:|(\d+))$/`。新版 platform-tools `adb forward tcp:0` 只回端口号（实测 `59632`），旧正则 `/tcp:(\d+)\s+tcp:/` 失配导致 RPC 验证首跑 FAIL。
4. **`state.apiPath` + `rpc_status` detail**：断言 detail 现显示 `POST /api/pluginInventory/list → HTTP 200`。
5. **spec 兼容**：`applyAction` 接受 `wait_for: engine_listening`（≡ `engine_listening: true`），修 eng-plugins-001 s1「无法识别的 action 参数」契约缺口。
6. **profile 路径解析修正（测量诚实性）**：`engineHomeRel()` 按 `files/engine-current` 指针文件（内容=当前 engine 目录名，如 `3d9ebfe2adb8aa83`）解析当前 engine 目录；原 `ENGINE_HOME_REL='files/engine-*/…'` glob 在 run-as shell 不展开（真机实证），曾致 s2/s3 测出 0 计数（驱动 bug 而非真实发现）。`profilePlugins()` 与 `profile_cordis_patch_present` 均改用解析路径，失败回落旧 glob 口径。

## 验证证据

| 验证 | 命令 | 结果 |
|---|---|---|
| 信封单测（6 项：type/method/rpcId uuid/payload 平面对象/键序/端口轮换） | `.tmp/t5b-envelope-test.mjs`（已删） | 6/6 PASS |
| mock 回归（最终） | `qa run --spec specs/example/example-001.yml --device mock --run-id t5b-mock-regress-final` | PASS 4/4，exit 0 |
| emulator 复跑（serial 显式） | `qa run --spec specs/onboarding/ui-settings-001.yml --device emulator --serial emulator-5554 --run-id t5b-emulator-rerun` | exit 1：`am start` 失败 `com.dsh.shell` 未装——如实 FAIL 属预期（模拟器未装包） |
| 真机 RPC 信封流（手动） | `.tmp/t5b-rpc-verify.mjs`（已删）：GET /?token=→303 set-cookie `dsh-auth-…`；POST /api/pluginInventory/list→200 `server-response` entries；对照单段 /api/plugins→404 设计行为 | PASS |
| eng-plugins-001 真机 e2e（最终） | `qa run --spec specs/eng/eng-plugins-001.yml --device real --run-id t5b-real-rpc-e2e3` | s1/s3/s4/s5/s6 PASS；s2 FAIL 1/10；exit 1 |

### 真机 e2e 明细（t5b-real-rpc-e2e3）
- s4/s5 PASS：**驱动 RPC 通道在真机上信封正确性成立**——GET /?token=（token 取自当次 logcat entryUrl，§6 轮换口径，端口实测从 38095 轮换到 41831）→ Set-Cookie 落地 → 带 Cookie POST 两段式 → HTTP 200。
- s3 PASS：cordis.patch.yml 在位（engine-current 指针解析生效）。
- s2 FAIL（真实口径差异，**spec 侧问题，非驱动 bug**）：profile node_modules 实测 **7** 个 manifest 插件（期望 9/10），且目录名用**连字符**（`dsh-skin-market`、`billion-context`、`dsh-better-sidebar`…）而 spec 断言键用**下划线**（`plugin_dsh_skin_market`、`plugin_billion_context`）。→ 交 spec-writer：manifest 命名口径连字符 vs 下划线 + 插件清单数量（7 vs 9，疑似 D-QA-6① 真机侧复证：该真机 engine 目录 `engine-3d9ebfe2adb8aa83` 与 t27 manifest sha16 `22ada28d0f500f2b` 不一致，历史状态非冷启动构建）。

## 遗留 / 建议

- s2 的 spec 命名与清单修订（spec-writer 域）；真机插件在位结论待冷启动构建后复测。
- `files/engine-current` 指针口径已按真机实证固化；若未来设备改为目录/软链，`engineHomeRel()` 的正则失配会回落 glob 口径（如实报缺测，不会静默错数）。
