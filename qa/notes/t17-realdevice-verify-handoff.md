# t17-realdevice-verify-handoff.md — QA-T17 真机全面验证交接

- 执行：framework-engineer（t20，attempt 7c0102da-6b74-4a00-aac9-9668dcfc4e1a）
- 日期：2026-12-30 23:46
- 依据：KANBAN 任务卡 QA-T17 + D-QA-11（pm clear 授权，R7 confirm 以环境变量 QA_ALLOW_PM_CLEAR=1 留痕执行）+ 队长范围调整指令（聚焦真机增量，L3/L4 撞驱动缺口如实归因不硬磕）

## 1. pm clear 冷首启闭环（ONB-FIRST-001）

规范跑（reports/t20-onb-first-v4/，pm clear 带 QA_ALLOW_PM_CLEAR=1 门控留痕）：

| 步 | 结果 | 说明 |
|---|---|---|
| s1 冷首启 | **FAIL（步骤超时 180s）** | 见真实发现 R1 |
| s2 engine 目录 | 2/3 PASS | engine-811013fbaa84ad08 落位、正则命中；sha 联动 FAIL（见 R2） |
| s3 listening | 3/4 PASS | entryUrl 取到、端口/token 在位；logcat_contains 窗口未含（缓冲轮转） |
| s4 HTTP 401 | PASS | 引擎 HTTP 面就绪 |
| s5 截图 | PASS | 证据链完整 |

**真实发现 R1（产品侧，建议登记）**：冷首启 listening 实测 85-200s 波动（v2 85s / v3、v4 >182s），
libnode 140MB 解包 ~51s + node 启动 ~34s，ShellActivity 自身 5×45s 重试窗口。spec s1
params.timeout_ms=180s 预算被真机实测击穿（v3/v4 均在 182s 超时后引擎才 listening）。
s1 按 R6 如实 FAIL（步骤超时契约正确），但引擎随后照常拉起（s3/s4 PASS 证据）。
**建议**：spec-writer 将 onb-first-001.yml s1 timeout_ms 提至 300s，或引擎侧优化冷启
（ShellActivity 重试窗口 225s 与实测吻合，说明慢冷启在设计预期内但超出用例预算）。

**真实发现 R2（构建侧，扩展 D-QA-10②）**：真机 files/engine-811013fbaa84ad08（当前 APK 内嵌
engine.zip 解压落点）≠ repo/out/t27 装配清单 archive.sha16=22ada28d0f500f2b，且 repo/out
全部 6 份清单均无 811013fb——**当前装机 APK 的内嵌引擎没有对应装配清单**，构建管线缺口在真机侧
二次证实（D-QA-10② 模拟器侧同结论）。修构建后 `QA_APK_EMBED_MANIFEST` 指向新清单可闭环。

## 2. real-only 4 例实跑（reports/t20-*/）

| 用例 | 结果 | 归因 |
|---|---|---|
| SHKADB-001 | s1/s3 红 | 驱动缺口：adb_mode: self_connect、input_via: remote_input 未实现（同 t19 L3/L4 类） |
| AUTOCHARGE-001 | s1 红 | 驱动缺口：trigger: charging + physical_unplug_plug 未实现 |
| AUTOAGENT-001 | s1 红 | 驱动缺口：trigger: agent + lan_mode 未实现 |
| UPGCOMPAT-001 | s1/s2 红 | 驱动缺口：snapshot: pre_upgrade、channel/confirm 未实现 |

4 例红全部为驱动 action 参数缺口（~190 项补全任务范围内），非产品缺陷；shot 步全部 PASS。

## 3. SHK-CARD-001 真机 Shizuku 态（队长点名项）

- 真机 Shizuku **当前就绪**（设置页 Shizuku 区实测文案："Shizuku is ready; app 13.6.0.r1086.2650830c;
  server API 13 (needs 11+); next: nothing to do"，reports/_real-shizuku-tap.xml）
- 未就绪卡片**正确缺席**（就绪分支：卡片消失并自动继续——FR-SHK-4 的另一半在真机得证）
- 未就绪分支（卡片在位）**本次不可观察**：需停 Shizuku server，属用户环境态变更，超出测试写域；
  模拟器侧同样不可复现（adb 通道恒就绪）。**结论：SHK-CARD-001 未就绪分支待用户环境可停
  Shizuku 时补验，或判 emulator/real 双端不可验、仅保留就绪分支证据**。
- 附带真机证据：Shizuku 区七入口渲染正常（返回/授权/打开 Shizuku/安装 Shizuku/开发者选项/
  局域网访问/悬浮球/开机自启），FR-SHK 区真机 UI 健康。

## 4. 真机增量绿证据

- **UI-SET-001 真机 4/4 PASS exit 0**（reports/t20-ui-settings-real-v2/）——真机驱动路径
  端到端可用（首跑因设备锁屏红，滑动解锁后全绿；解锁操作留痕）。
- ONB-FIRST-001 s2/s3/s4 PASS（引擎链路真机证据）。

## 5. 驱动侧修复（repo/qa/engine/src/drivers/real.mjs，非产品缺陷）

1. findApkManifest 兜底路径锚定：path.resolve('repo/out') 随 cwd 漂移落空 → 改 import.meta.url
   上溯四级锚定 repo 根（此前 cwd=repo/qa 时解析成 repo/qa/repo/out）。
2. engineDirs 口径修正：engine_dir_count/name_regex 只数 sha16 形态目录（engine/、engine-current、
   engine-baseline-sha16、engine-staging、engine-trusted-keys.json 等运维条目不再误计）。
3. pmClearThenLaunch 自适应等待：固定 5s settle 改为轮询 'dsh web listening' logcat（外层 step
   超时由 cli 统一裁决），消除解压中途断言假红。
mock 回归 exit 0 验证通过（example-001）。

## 6. 对后续任务的输入

- 驱动补全任务（~190 项）应优先补：adb_mode/input_via/trigger: charging|agent/snapshot/
  channel/confirm 等 L5 action 参数 + shizuku_not_ready_card_present/shell_channel 等键。
- onb-first-001.yml timeout_ms 180→300 待 spec-writer 修订（或队长裁决改判口径）。
- SHK-CARD-001 未就绪分支补验条件：用户环境可停 Shizuku server。
- R2 构建清单缺口并入 D-QA-10 报用户。

## 7. 产物清单

- reports/t20-onb-first-v4/（规范冷首启 result.json/report.html/shots；v1-v3 为调参过程留痕）
- reports/t20-{shkadb-001,autocharge-001,autoagent-001,upgcompat-001}/（4 例）
- reports/t20-ui-settings-real-v2/（真机绿证据）
- reports/t20-shk-card-real/ + reports/_real-shizuku-tap.xml（Shizuku 区真机探针）
- engine/probe-tap.mjs（新增：点按节点+转储探针）、engine/probe-nodes.mjs（t19 已有）
