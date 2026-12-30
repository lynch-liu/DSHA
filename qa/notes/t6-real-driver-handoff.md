# QA-T6 真机驱动交接（t6-real-driver-handoff）

**写域**：`repo/qa/engine/src/drivers/real.mjs`（新增）+ `registry.mjs`（注册 real）+ 本笔记。
**基座复用**：`emulator.mjs`（t5 handoff）——真机驱动包一层 emulator 基座，L1-L4 键全部委派基座，本文件只叠加 L5 真机专项。

## 1. 交付物

- `src/drivers/real.mjs`：`createRealDriver(opts)`，与 emulator 同接口（applyAction / evaluateAssert / screencap）。
- `registry.mjs`：`real` 已注册，`--device real` 可派发（`AVAILABLE_DEVICES` 现为 mock/emulator/real）。
- 真机 serial 解析：`--serial` 显式 > 缺省取唯一非模拟器 device 行（真机常以 `IP:port` 形态出现）；多台时报错要求显式。

## 2. L5 真机专项（ONB-FIRST-001 断言键口径）

| 键 | 口径 | 实现 |
|---|---|---|
| `engine_dir_count` / `engine_dir_name_regex` | 首启解压落 `files/engine-<sha16>/`，目录名正则 `^engine-[0-9a-f]{16}$` | `run-as com.dsh.shell ls files`（t65 口径） |
| `engine_dir_sha_matches_assets` | 设备 engine 目录须命中装配清单 `archive.sha16` | 清单发现序：`params.apk_manifest` > `QA_APK_EMBED_MANIFEST` > `repo/out/**/apk-embed-manifest.json` 最新一份（如实报路径）；语义=目录全集中存在命中项（历史态设备会留多个 engine-*，若强求 count=1 会把历史升级残留误判为失败） |
| `logcat_contains` / `entry_url_*` | 当次 logcat 取 `entryUrl`（§6 轮换口径，端口/token 不硬编码） | `adb logcat -d` 正则提取 |
| `http_status` | 未鉴权探活 401 = listening 证据（RUNBOOK） | `adb forward tcp:0` → `GET /` → 释放转发 |
| `shizuku_ready` | Shizuku 就绪态 | `pm list packages | grep shizuku` |
| `runtime_permissions_granted` | 权限实授 | `dumpsys package` 计 `granted=true` |
| `screen_off` | 后台屏 | `dumpsys power` mWakefulness=A |

## 3. R7 纪律（硬门控，已验证）

`s1 action pm_clear_then_launch` **仅在** `params.confirm_pm_clear=true` 或环境变量 `QA_ALLOW_PM_CLEAR=1` 时执行 `pm clear` + 启动 MainActivity；否则该步 FAIL 并报「须队长向用户确认后显式开启；驱动不擅自清数据」。冒烟实测：未确认时 s1 如实 FAIL、exit 1，**未清任何数据**（设备 engine 目录仍 7 项历史态）。

## 4. 验证结果（reports/ 产物）

- `t6-real-smoke{,2}/`：`--serial 192.168.31.157:38479` 派发，5 步全执行；s5 截图真实 250KB；exit 1（R7 门控 + 历史态断言，符合预期）。
- `t6-real-autoserial-final/`：**不带 --serial** 自动选机派发成功（验收①达成），同上结果。
- `t6-final-regress/`：mock 回归 exit 0（real 注册未伤 mock 路径）。

## 5. 踩坑记录（下游必读）

1. **`\r` 锚点 bug（已修）**：`adb devices` 文本行除末行外带 `\r`，`trim()` 只处理整串尾；`/^(\S+)\tdevice$/` 会误杀真机行（末行 emulator 侥幸匹配）。修复=逐行 `replace(/\r$/,'')` 后再锚定。emulator.mjs 的正则无 `$` 锚点，未受影响。
2. **WiFi adb 秒级抖动**：真机（192.168.31.157:38479）连接存在秒级掉线窗口，`adb devices` 时有时无；resolveRealSerial 已加 3 次 × 400ms 重试，仍可能撞上长掉线窗口——连不上时先 `adb connect <ip:port>` 再跑。
3. **历史态 ≠ 首启态**：未 pm clear 的设备 files/ 下有 7 项 engine-*（engine-3d9ebfe2adb8aa83、baseline-sha16、current、staging、trusted-keys.json 等）。s2 的 count/regex 断言只在**冷首启后**成立；闭环验收必须先过 R7 确认再跑。
4. t14 的 apk-embed-manifest.json 是 dry-run 夹具（sha16=967e…），**不可作验收件**；验收件以当次装配清单为准（当前 t27=22ada28d0f500f2b）。

## 6. 验收② 待办（队长编排，R7）

队长向用户确认 pm clear 范围后：`params.confirm_pm_clear=true`（或 `QA_ALLOW_PM_CLEAR=1`）重跑 `qa run --spec specs/onb/onb-first-001.yml --device real`，预期 s1 冷首启 → s2 三断言全过（目录恰 1 项且命中清单 sha16）→ s3/s4 listening/401 → s5 截图；产物落 reports/。
