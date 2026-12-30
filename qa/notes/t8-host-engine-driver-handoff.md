# QA-T8 交接：L1/engine 主机侧驱动（host-engine.mjs）

- 任务：t10（QA-T8 L1/engine 主机侧驱动）· attempt fe9ef14d
- 写域：repo/qa/engine/src/drivers/host-engine.mjs（新增）+ registry.mjs 注册；另修 cli.mjs 直跑守卫（见 §4）
- 口径来源：notes/t4b-onb2-assets-handoff.md（FR-ONB-2 资产口径）+ D3-EMBED apk-embed-manifest.json 指纹语义

## 1. 驱动实现（零依赖，Node ≥18）

- ZIP 中央目录手写解析：EOCD（0x06054b50，尾部 64KB 扫描）→ totalEntries/cdSize/cdOffset → 条目（0x02014b50：method@10/compSize@20/uncompSize@24/nameLen@28/extraLen@30/localOff@42），条目数校验。
- readEntry 流式：method=0 STORED 直读；method=8 DEFLATE 经 createInflateRaw 管道（sha256 全程流式，不落全包）。
- entryElfMachine：首 chunk 前 20 字节 → ELF 魔数（7f454c46）+ e_machine@0x12（0xb7=aarch64 / 0x3e=x86-64）。
- applyAction：apk_source=build_apk_artifact（repo/android/build 最新 shell*.apk 按 mtime；QA_APK_PATH env 覆盖；params.apk_path 显式指定）；list_entries → entry_excerpt 前 40 条。
- evaluateAssert：s2（apk_engine_zip_present / engine_zip_size_min / engine_zip_sha_recorded 流式实测）、s3（libnode_abi_count / 双 ABI present / 双 ELF machine）、s4（libc++_shared 双 ABI）、s5（apk_sha_recorded / engine_zip_sha_in_apk_manifest / engine_sha_matches_apk_fingerprint，联动键 internalOk/contentOk/nameOk 三态拆分）。APK 未解包时全部键如实报「APK 未解包」。
- captureShot 同步（与 cli.mjs line 121 同步调用契约一致）：encodePng 320×480 确定性占位图（seed=APK sha 派生）+ .txt unzip-l 摘录 sidecar。
- engine.zip sha session 缓存（358MB 不重复解压）。
- D-QA-7：只读 APK（中央目录 + 条目流式），不装包、不碰设备、不写 APK。

## 2. 路径锚定修复（首跑暴露）

- 旧实现 path.resolve('repo/android/build') 依赖 cwd：从 repo/qa 启动解析到 repo/qa/repo/android/build（ENOENT，t8-elf-repro 实测）。改为 fileURLToPath(import.meta.url) 上溯 4 级锚定 REPO_ROOT（= C:/LOCAL/DSHA/repo），APK_BUILD_DIR=REPO_ROOT/android/build、清单扫描=REPO_ROOT/out。

## 3. e_machine 读取修复

- 旧实现 chunks.push + `if (chunks.length>4) chunks.shift()`：多 chunk 时文件头被挤出 → 魔数读到 00000000（s3 双 ELF 全 FAIL）。改为只取首 chunk 前 20 字节。

## 4. cli.mjs 直跑守卫（引擎级修复，影响所有后续任务）

- cli.mjs 此前只 export main、无直跑入口：`node cli.mjs run --spec …` 静默 exit 0 什么都不做（t8 首跑踩到；此前各轮 e2e 均为包装脚本调用 main 的产物）。补守卫：`process.argv[1]` 解析后与 import.meta.url 相等则 `main(process.argv.slice(2)).then(exit)`。补后 mock 回归 exit 0、host-engine e2e 正常出产物。

## 5. 实跑结果（ONB-ASSETS-001 --device host-engine）

产物：repo/qa/reports/t8-host-e2e-final/（result.json + report.html + shots/onb-assets-001-s6.png + .txt 摘录）
- s1 PASS（1653ms）：shell.apk（sha256=35c5c9242545c92c53a2837601ebf83c58b1b046563a68e5854fd92e33210140，48 条目）
- s2 PASS 3/3：engine.zip 358154001 B（method=8），流式 sha256=c83b414f0513daa592f6fd6e025b0f5c3f8cf818f0409ec7e31d9a17cbbed5ae
- s3 FAIL 4/5：libnode 双 ABI 在位 ✓；arm64 ELF e_machine=0xb7 ✓；**x86_64/libnode.so ELF e_machine=0xb7（aarch64）≠ x86-64 —— 构建产物缺陷：x86_64 槽位与 arm64 字节相同（sha 43c228f9ca3aadb79100aacb3aeaea2dbfd1dceef7a871be84f38b05020513c1）**
- s4 PASS 2/2：libc++_shared.so 双 ABI 在位
- s5 FAIL 2/3：apk_sha_recorded ✓、engine_zip_sha_in_apk_manifest ✓（装配清单 archive.sha256=22ada28d…）；**engine_sha_matches_apk_fingerprint FAIL：实测 sha16=c83b414f0513daa5 vs 最新清单 artifactName=apk-embed-22ada28d0f500f2b（repo/out/t27/apk-embed-dual/，2026-12-23）——当前 shell.apk（22:16 构建）无对应新 apk-embed-manifest，装配清单未随构建再生效（构建管线缺口）**
- s6 PASS：截图 + unzip-l 摘录
- 退出码 1（如实 FAIL，R6：不静默降级）

## 6. 回归

- mock：repo/qa/specs/example/example-001.yml --device mock → exit 0 全绿（reports/t8-mock-regress/）。

## 7. 待队长裁决 / 下游

- 构建侧两缺口（spec 侧如实 FAIL，驱动无责）：① x86_64/libnode.so 装的是 AArch64 二进制；② shell.apk 构建后 apk-embed-manifest 未再生效（指纹联动键因此 FAIL）。修构建后重跑本用例即可闭环（qa run --spec specs/onb/onb-assets-001.yml --device host-engine）。
- t11（QA-T5c 插件目录键映射）依赖 t8，已解锁待派。
