# QA-T13 交接：UPGSIGN-001 fixture 补齐 + 实跑验证

- 任务：t16 [qa-t13] QA-T13 UPGSIGN-001 fixture 补齐 + 实跑验证，attempt `d13f04c1-2d02-49a9-a0ae-f33310c9ea44`
- 写域：`repo/qa/fixtures/`（新增 6 文件）+ `repo/qa/engine/src/drivers/host-engine.mjs`（升级清单门禁镜像，引擎域自持）
- 上游依赖：QA-T1（schema）、QA-T2（引擎）、upgsign-001.yml（spec-writer 批次 1，fixture 声明 `fixtures/engine-latest-badsha.json` / `engine-latest-badsig.json`）

## 交付物

### 1. fixtures（repo/qa/fixtures/，静态 JSON+zip，QA throwaway 密钥签名）

| 文件 | 内容 |
|---|---|
| `engine-latest-badsha.json` | format 1 清单，zip.sha256 故意全 0；Ed25519 签名**有效**（QA 密钥）→ 门禁走到 sha 段拒装 |
| `engine-latest-badsig.json` | zip.sha256 与实测一致；签名末两位翻转损坏 → 签名段拒装 |
| `engine-latest-good.json` | 对照组：签名有效 + sha 一致 → 门禁全绿放行 |
| `engine-latest-minshell.json` | 补 UPGINDEP-001（FR-UPG-7）fixture：签名有效、minShellVersionCode=999 不兼容 |
| `engine-fixture.zip` | 186 B 确定性 STORED zip（单条目 engine/VERSION.txt，固定时间戳 → 字节确定、sha 可复算） |
| `qa-trusted-keys.json` | QA throwaway 公钥表（keyId `qa-fixture-20261230`）；私钥在仓库外 `C:\LOCAL\DSHA\.qa-fixture-key.pem`（非生产密钥，不入库） |

### 2. 驱动：host-engine.mjs 升级清单门禁（镜像壳口径）

- 口径来源：`android/src/com/dsh/shell/EngineManifest.kt` validate() 固定顺序：format → abi/minSdk → minShellVersionCode → keyId → 签名 →（下载后）SHA-256；`canonicalWithoutSig` = 去 sig、剔除空串/null、键名字典序、紧凑分隔、数组保序；Ed25519 over canonical UTF-8（verifyEd25519 :189-193）。与 `engine/tools/verify-prod-manifest.mjs` 同口径。
- 入口：`action params.manifest_path`（spec 路径 `fixtures/xxx.json`，驱动解析到 repo/qa/fixtures/）→ `runUpdateGate`（导出）→ state.lastGate → assert 直读门禁键（rejected/reject_reason/current_unchanged/bad_files_removed/blocked/block_reason/no_silent_downgrade/apk_update_independent/engine_update_independent）。
- reject_reason 取小写蛇形（两 spec expect 口径）；Kotlin 原始码（MANIFEST_FORMAT 等）记 detail 排障。
- **D-QA-7 兼容**：纯主机 fixture 只读——不下载、不解压安装、不碰设备；「安装」在主机门禁层语义 = 门禁全绿放行（rejected=false），实际安装为设备侧。
- trusted-keys 默认加载 fixtures/qa-trusted-keys.json + engine/trusted-keys/dsh-prod-20261228.json 合并（只读）。

## 验证证据

| 验证 | 命令 | 结果 |
|---|---|---|
| UPGSIGN-001 实跑 | `qa run --spec upgsign-001.yml --device host-engine --reporter json` | **exit 0**：s1/s3 action PASS（badsha/badsig 拒装）；s2 4/4（rejected=true / reject_reason=sha256_mismatch / current_unchanged=true / bad_files_removed=true）；s4 3/3（rejected / signature_invalid / current_unchanged）；s5 shot 10356 B + txt 报告 sidecar |
| 对照组（good） | runUpdateGate 直跑 good fixture | rejected=false（门禁全绿放行）——拒装门禁的对照组成立 |
| badsha/badsig 归因 | 同上 | badsha→sha256_mismatch（签名有效，走到 sha 段）；badsig→signature_invalid（sha 一致，签名段拦）——两段独立可归因，顺序符合 §4.3 |
| 附加：UPGINDEP-001 | `qa run --spec upgindep-001.yml --device host-engine` | **exit 0**：s2 3/3（blocked / block_reason=min_shell_version_code / no_silent_downgrade）；s3 2/2（双通道独立） |
| mock 回归 | `qa run --spec example-001.yml --device mock` | exit 0（PASS 4/4，引擎管线无回归） |
| 语法 | `node --check host-engine.mjs` | exit 0 |

## 口径注记 / 遗留

- UPGSIGN-001 为 host-gate 用例（surface=engine，L1 主机侧）：mock 驱动不实现清单门禁（mock 状态无 rejected 等键），跑 mock 会如实 FAIL——回归口径以 example-001 mock + host-engine 实跑为准。
- 设备侧「拒装后删文件、current 不切换」的真机负例仍属主机门禁覆盖范围外的真机验证（PRD FR-UPG-2 注记「真机负例未见报告，属主机测试」未变）。
- fixture 私钥为 QA throwaway（非生产密钥）；生产密钥验签路径由 verify-prod-manifest.mjs 既有工具承担，fixture 不涉及。
