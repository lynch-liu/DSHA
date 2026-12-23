# T102-PREP 证据 · 引擎确定性出包脚本草案与工作流骨架

日期：2026-12-23（Asia/Shanghai）· 状态：**本机干跑通过；正式出包/发布/真机均未执行**。

设计依据：[`engine/dist-payload-plan.md`](../../../engine/dist-payload-plan.md) v1.0（D1/D2/D3）。
操作说明与执行边界见 [`engine/README.md`](../../../engine/README.md#t102-prep--引擎出包脚本草案)。
本文记录可复核的实测值；`repo/out/` 下所有试跑件与日志均 gitignore、不随提交入库。

## 1. 环境与输入

| 项 | 值 |
| --- | --- |
| 主机 / shell | Windows x64；PowerShell 5.1；Git Bash 5.3.20（`C:\Program Files\Git\bin\bash.exe`） |
| Node | v24.22.3（`C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe`） |
| 独立校验器 | 同一 runtime 的 Python 3 标准库 `zipfile`/`zlib`/`hashlib`（非打包器自身校验代码） |
| 真实只读输入 | `repo/engine/prebuilts/arm64-v8a/`（`libnode.so`、TOC、头文件、`SHA256SUMS.json` 93 项） |
| 参考前端载荷 | `repo/engine/web-dist/` 经 D1 筛选为 14 文件；标记为 S-1a dirty 工作树参考输出，**不是干净上游 CI 产物** |
| 台账报告 | `repo/out/engine-upgrade-report.json` 只读拷贝进夹具；结论 `ok=true, candidate=0.3.0-rc.4, base=0.2.2-rc.5` |
| 合成引擎树 | 夹具生成 16 个文件，不含 `@deepseek-ai/dsh-web-frontend`；打包时注入包元数据与 14 个真实 dist 文件，共 31 条 |

未修改 `engine/prebuilts/`、`js/patches/`、`tools/dsh-upgrade-ledger.mjs`、`js/ledger/` 或 T001 的
`build-libnode.sh`。台架仅在 `repo/out/engine-dryrun*` 写试跑件与验证脚本。

## 2. 干跑与确定性

```bash
export NODE="/c/Users/ishan/.dsh/dsh-runtimes/dsh-next-primary-runtime/dependencies/node/bin/node.exe"
"$NODE" engine/tools/make-dryrun-fixture.mjs --out out/engine-dryrun-fresh
bash engine/build-engine.sh --dry-run-fixture --allow-reference-dist \
  --engine-tree out/engine-dryrun-fresh/engine-tree \
  --dist-bundle out/engine-dryrun-fresh/inputs/web-dist \
  --ledger-report out/engine-dryrun-fresh/inputs/engine-upgrade-report.json \
  --expected-dsh-version 0.3.0-rc.4 --engine-version 0.0.0-dryrun \
  --expect-dist-digest 287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 \
  --expect-artifact-name web-dist-0.3.0-rc.4-287aa4e5 \
  --out out/engine-dryrun-fresh/result
```

夹具生成输出（节选）：

```text
[dryrun-fixture] engine-tree=...\out\engine-dryrun-fresh\engine-tree（16 个合成文件；不含 @deepseek-ai/dsh-web-frontend，待打包脚本注入）
[dryrun-fixture] dist-bundle=...\inputs\web-dist（14 文件 / 857748 B / digest=287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 / sha8=287aa4e5）
[dryrun-fixture] dist artifact-name=web-dist-0.3.0-rc.4-287aa4e5 upstreamCommit=s1a-worktree-dirty-287aa4e5
[dryrun-fixture] 提醒：此夹具为试跑件，releaseEligible=false，不可发布、不可作为真机验收件
```

打包退出码 0，输出（首次直接 `node` 与之后经 `build-engine.sh`、以及全新
`out/engine-dryrun-fresh` 从零重建的输出哈希一致）：

```text
[build-engine] 模式: dry-run-fixture（本机干跑试跑件，releaseEligible=false，不可发布）
[build-engine] runtime: C:/Users/ishan/.dsh/.../node.exe (v24.22.3) · repo: /c/LOCAL/DSHA/repo
[engine-pack] 模式: dry-run-fixture（releaseEligible=false） — 试跑件，不可发布
[engine-pack] 台账门禁: ok=true candidate=0.3.0-rc.4 base=0.2.2-rc.5
[engine-pack] dsh/engine/Node/ABI: 0.3.0-rc.4 / 0.0.0-dryrun / v24.22.3 / arm64-v8a
[engine-pack] dist: 14 文件 / 857748 B / sha256=287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2 / sha8=287aa4e5
[engine-pack] dist artifact=web-dist-0.3.0-rc.4-287aa4e5 upstreamCommit=s1a-worktree-dirty-287aa4e5
[engine-pack] libnode: sha256=0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c bytes=138701472（93 项预编译清单逐文件复核通过）
[engine-pack] 锚点: 本次写入 node_modules/@deepseek-ai/dsh-web-frontend；require.resolve 自检通过
[engine-pack]   dist/index.html 存在；stub.version=0.3.0-rc.4 == dist.version == 台账目标；exports 含 ./package.json 与 ./dist/*
[engine-pack] payload: 31 文件 / 940027 B / 清单摘要=fe36a81f2402f97dfd56ec966d16c049fa5d18332e485e6c4f74f357a9fd394c
[engine-pack] engineSha16=9d95e038f53a9bbf（sha256=9d95e038f53a9bbfa3ddf54023b135fa67f50a93ebb65ee5110a5c1b96d7baac）
[engine-pack] engine.zip: 511321 B / sha256=967efffcc920aedb47e2805409e74d6362414f21c724cd7bfbb1be9b71f85def
[engine-pack] 体积: 原始 940027 B → 归档 511321 B（节省 45.61%，归档/原始=0.5439）
[engine-pack] 前端 dist 切片: 14 文件 / 原始 857748 B / 写入 archive 500419 B
[engine-pack] artifact-name=engine-dryrun-fixture-9d95e038f53a9bbf
[engine-pack] PASS（dry-run-fixture；非发布件）
```

**警告**：511,321 B / 45.61% 来自 31 文件合成夹具，不能当成实际引擎体积或压缩率；
其中前端 dist 切片（857,748 B → record 500,419 B）是本夹具里真实参考载荷的实测，
其余 17 个文件是合成内容。没有产出真实引擎 `engine.zip`。

### 产物哈希（`out/engine-dryrun-fresh/result/`）

| 产物 | 字节 | SHA-256 |
| --- | ---: | --- |
| `engine.zip` | 511,321 | `967efffcc920aedb47e2805409e74d6362414f21c724cd7bfbb1be9b71f85def` |
| `engine-manifest.json` | 5,242 | `9a13eb611f5b7564732a6a3ebd0eb5fd20841fc219bc941333d9a8b561a44293` |
| `engine-size-report.json` | 2,364 | `626f287920b48a6e57f934d0a5ad9aa4b053d963e558aeefb4174ca30f57fd50` |
| `engine-size-report.md` | 2,515 | `151d49296c34c2f29eaea2ae9d2e3218ff284afce78abf32b918ffcb7096877f` |
| `engine.sha256` | 77 | 内容：`967efffc…71f85def  engine.zip`；同目录 `sha256sum -c engine.sha256` → `engine.zip: OK` |

首次 `out/engine-dryrun/result`、`result-bash` 与全新 `out/engine-dryrun-fresh/result`
的四个产物哈希逐一相同；`result-bash` 的锚点第二次运行时幂等跳过。GitHub outputs
（`github-output*.txt`）实值：`artifact-name=engine-dryrun-fixture-9d95e038f53a9bbf`、
`engine-version=0.0.0-dryrun`、`engine-sha256=967efffc…71f85def`、
`engine-sha16=9d95e038f53a9bbf`、`dist-digest=287aa4e5…9cbf5c2`、`release-eligible=false`。

### manifest 关键字段

```text
schemaVersion=1 kind=engine-manifest profile=dry-run-fixture releaseEligible=false
engineVersion=0.0.0-dryrun dshVersion=0.3.0-rc.4 nodeVersion=v24.22.3
nodeCommit=e63cab040c09d43ceef8cb35508c40044614e906 abi=arm64-v8a
nodeAbiTag=arm64-v8a-v24.22.3 format=engine-zip-1 keyId=null（干跑；release 模式必须由 ENGINE_SIGN_KEY_ID 注入，缺失即失败）
ledger={candidate:0.3.0-rc.4, base:0.2.2-rc.5, ok:true}
dist={version:0.3.0-rc.4, sha256:287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2,
      sha8:287aa4e5, artifact:web-dist-0.3.0-rc.4-287aa4e5,
      upstreamCommit:s1a-worktree-dirty-287aa4e5,
      manifestSha256:4a0eef7b5f95fe80bd3bcb9d1b919c72c3ee1aa37ade444fc6e5c8f5c98d90c1,
      fileCount:14, bytes:857748, files:[14 项 path/bytes/sha256]}
libnode={sha256:0cde2414d82e53822e93db7ed3f48f81797a4ae80d2039479294a786dd30519c, bytes:138701472,
         tocSha256:4c25d5d5d598213cb4e67570a986adb1d61f149bdd9f3c1721ed4c02d44788a7, tocBytes:872774,
         prebuiltDigest:f4a17e7a226170a1af88d8dcd509f95245a547229969df07d02c5a0270c1e9b4,
         listedFiles:93, listedBytes:140930456, nodeVersion:v24.22.3, abi:arm64-v8a}
payload={algorithm:sha256, files:31, bytes:940027, digest:fe36a81f2402f97dfd56ec966d16c049fa5d18332e485e6c4f74f357a9fd394c}
archive={name:engine.zip, bytes:511321, sha256:967efffc…71f85def, entries:31, zip64:false,
         mtime:"1980-01-01T00:00:00Z (DOS date 0x0021, time 0x0000)", fileMode:"0100644", flags:"0x0800", extraFields:"none"}
```

### attempt 3 补强（2026-12-23）：manifest 字段补齐与 keyId 门禁

任务口径要求 manifest 含 `version / abi / nodeAbiTag / format / sha256 / size / dist.sha8 / keyId`。
attempt 1/2 的 manifest 已有 version(engineVersion)/abi/sha256(engineSha256 + archive.sha256)/
size(archive.bytes)/dist.sha8，但缺 `nodeAbiTag`、`format`、`keyId` 三项。本轮在
`engine/tools/engine-pack.mjs` manifest 构造处补齐（`nodeAbiTag = <abi>-<nodeVersion>`，
源自 prebuilts SHA256SUMS.json，对齐 plan.html:326 的「native/ 产物标签」；`format =
engine-zip-1`；`keyId` 干跑为 null、release 模式读 `ENGINE_SIGN_KEY_ID`，缺失即抛错
不产出 zip），并复跑两次全新构建验证：engine.zip 仍为 `967efffc…71f85def`（manifest
不入 zip，归档不受影响），manifest 哈希由 `2da6f2a3…` 变为 `9a13eb61…`，两次运行一致；
外部 zipfile 校验再次 PASS。attempt 3 起 manifest 字节随本次字段补齐固定为
`9a13eb61…`，此前产物（`2da6f2a3…`）为字段补齐前版本，两者都不可发布。

### 体积报告

```text
local records 508,073 B + central directory 3,226 B + EOCD 22 B = 511,321 B
deflate 25 条 / store 6 条（dist 的 apple-touch-icon.png、3 个 woff2、fixture README、非 ASCII 说明.txt）
frontendDist 切片: files=14 rawBytes=857748 compressedBytes=498990 recordBytes=500419
other 切片:        files=17 rawBytes=82279  compressedBytes=6353   recordBytes=7654
按包 recordBytes（降序）:
  @deepseek-ai/dsh-web-frontend 500631 (15 文件，含 stub package.json)
  fixture-only-dep 3309 · @deepseek-ai/dsh 1419 · @deepseek-ai/dsh-web-runtime 1261
  @deepseek-ai/dsh-web-app 1163 · another-fixture-pkg 290
```

## 3. 独立解包校验

Python 标准库 `zipfile` 打开全新 `out/engine-dryrun-fresh/result/engine.zip`，退出码 0、末行
`EXTERNAL VERIFY PASS`：

```text
result entries 31 testzip None
sha256 967efffcc920aedb47e2805409e74d6362414f21c724cd7bfbb1be9b71f85def bytes 511321
manifest: dry-run-fixture releaseEligible False engineSha16 9d95e038f53a9bbf
manifest archive: 511321 967efffc…71f85def
manifest payload: 31 940027 fe36a81f…a9fd394c
manifest dist: 14 857748 287aa4e5…9cbf5c2 web-dist-0.3.0-rc.4-287aa4e5
manifest libnode: 0cde2414…519c 138701472 toc 4c25d5d5…d44788a7
size slices: frontendDist {files:14, rawBytes:857748, compressedBytes:498990, recordBytes:500419}; other {files:17, rawBytes:82279, compressedBytes:6353, recordBytes:7654}
size packages: [('@deepseek-ai/dsh-web-frontend', 500631), ('fixture-only-dep', 3309), ('@deepseek-ai/dsh', 1419), ('@deepseek-ai/dsh-web-runtime', 1261), ('@deepseek-ai/dsh-web-app', 1163), ('another-fixture-pkg', 290)]
EXTERNAL VERIFY PASS
```

外部断言：31 条无重复且 names 按 UTF-8 字节升序；`testzip() is None`；每条 CRC 与 Python
`zlib.crc32(z.read(name))` 一致；`date_time==(1980,1,1,0,0,0)`；type 仅 stored/deflated；
`flag_bits & 0x800`；`(external_attr>>16)==0o100644`；`create_system==3`；extra/comment 空；
create/extract version 均为 20；归档注释空；包含
`node_modules/@deepseek-ai/dsh-web-frontend/{package.json,dist/index.html}`；
无 `/.bin/`、无 `.map`、无 `preview`。前两枚旧产物（`result`、`result-bash`）也经同一脚本
独立通过。

## 4. 负例（全部 fail-closed）

各负例的 `--out` 为独立 scratch 目录；均退出码 1，且无 `engine.zip` 残留。错误均以
`[engine-pack] 错误:` 开头。表内原因是实际日志摘录。

| 负例 | 注入方式 / 参数 | 实际拒绝原因 |
| --- | --- | --- |
| dist 摘要不符 | `--expect-dist-digest` 给 64 个 `0` | `dist 下载复核: 重算 digest=287aa4e5… 与上游…`（期望不符） |
| artifact 名不符 | `--expect-artifact-name web-dist-0.3.0-rc.4-deadbeef` | 计算得到 `web-dist-0.3.0-rc.4-287aa4e5`，与期望不符 |
| 锁定 commit 不符 | `--expect-upstream-commit 9e7a…120b`（对 S-1a reference bundle） | `dist upstreamCommit=s1a-worktree-dirty-287aa4e5 与锁定 9e7a… 不符` |
| 发布模式混用参考载荷 | `--release --allow-reference-dist` | `--release 不能与 --allow-reference-dist 同用（发布件必须来自干净上游 commit）` |
| 台账版本不符 | `--expected-dsh-version 0.3.0-rc.5`（台账 candidate 为 rc.4） | `台账报告 candidate="0.3.0-rc.4" ≠ 期望 dsh 版本 0.3.0-rc.5` |
| dist 篡改 | 复制 bundle，给 `dist/index.html` 末尾追加 0x0A（854→855 B） | `dist 下载复核: index.html 实际 855 B ≠ 清单 854 B` |
| 锚点冲突 | 复制引擎树，在锚点 `package.json` 写入 `sentinel` 标记的不同内容 | `锚点 node_modules/@deepseek-ai/dsh-web-frontend 已存在且内容与本次期望不同：拒绝覆盖…`；sentinel 原样保留、无 `.dsh-web-frontend.injecting` 残留、无 zip |
| `.bin` shim | 复制引擎树并添加普通文件 `node_modules/.bin/fixture-tool` | `引擎 node_modules 含 npm .bin shim 目录/文件（共 1 项，首项 .bin/fixture-tool）：装配阶段必须剪枝…` |

边界：未单独构造真实符号链接树做负例；代码在枚举时对任何非普通文件（含 symlink）
直接拒绝。`.bin` 负例用的是普通文件，验证的是显式路径拒绝规则。

## 5. 台账门禁（只读，不改台账）

本机外网受限，在线取样有 10 个包 `tar: Cannot connect`；改用已缓存的 tarball 复跑严格门禁
（不带 `--write-report`、不带 `--allow-known`）：

```powershell
$node = 'C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\node\bin\node.exe'
$env:PATH += ';C:\Program Files\Git\usr\bin'   # 补 GNU patch；保留 Windows 自带 tar
& $node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --base 0.2.2-rc.5 --offline
```

退出码 **0**，末行：

```text
PASS  candidate=0.3.0-rc.4 applies=16 drift=0 broken=[] known=[] retired=7 指南缺判定=0
```

与既有 `repo/out/engine-upgrade-report.json` 基线一致（applies 16 / retired 7 / 无
broken/无缺判定）。本机踩坑记录：在 Git Bash 里导出 `/usr/bin` 在 `tar` 之前，GNU tar
会把 `C:\…` 当远程主机而取样失败，出现 10 个假 BROKEN；用 Windows bsdtar 重跑即 PASS。
该验证不写报告、不改 `js/ledger/guides-seen.json`、`js/patches/` 或 `docs/`；
`git status -- js tools` 为空。工作流里的 `ledger` job 仍是 CI 在线严格门禁。

## 6. 工作流静态校验与未执行边界

用上游检出已有的 `js-yaml` 解析 `repo/.github/workflows/release-engine.yml` 并核对引用：

```text
YAML parse OK; top keys: name, run-name, on, permissions, concurrency, env, jobs
jobs: ledger | build-dsh-web-dist | build-engine | publish
ledger: needs=null outputs={target-version}
build-dsh-web-dist: needs=null outputs={artifact-name, dist-digest, dist-sha8}
build-engine: needs=[ledger, build-dsh-web-dist] outputs={artifact-name, engine-sha256, engine-sha16, engine-version, dist-digest}
publish: needs=[ledger, build-dsh-web-dist, build-engine] if inputs.publish == true
WORKFLOW STRUCTURE OK
```

校验所有 `needs[...]`/`steps...outputs[...]` 引用都能解析、无 TAB；`node --check` 三个
新增 `.mjs` 均通过。**未做**：actionlint、GitHub Actions 实跑、Linux 干净 runner 上四条
前端构建命令、T001 预编译产物 CI 取回、真实引擎树装配、`--release` 正式打包、T501 发布。
这些步骤在骨架中对应故意 `exit 1` 的 TODO，不能用本证据的干跑件越过。

**真机/模拟器专属**且本任务均未执行：adb 推送/解压、`.installed` 最后写、整树
`ATOMIC_MOVE` 到 `files/engine/<sha16>`、`current` 切换/回滚、WebView 冷启动、加载
`libnode.so` 并调用原生接口。manifest 里的 `libnode.so` 是真实产物的**只读清单复核**，
不等于运行时加载验证；本机也没有真实 `engine.zip` 可供真机安装。

## 7. 第二轮复跑验证（2026-12-23，t4 attempt 3）

上一轮交付（commit `008f221`）之后，本轮在**全新目录**上从零重建夹具并打包两次，
独立复核「重复构建哈希一致」：

```text
run1  engine.zip              967efffcc920aedb47e2805409e74d6362414f21c724cd7bfbb1be9b71f85def
run2  engine.zip              967efffcc920aedb47e2805409e74d6362414f21c724cd7bfbb1be9b71f85def
run1  engine-manifest.json    2da6f2a3e29cb634195292ba3fe6e594ee0fe5bdfe6f6f1cd2b525d4ed245d33
run2  engine-manifest.json    2da6f2a3e29cb634195292ba3fe6e594ee0fe5bdfe6f6f1cd2b525d4ed245d33
run1  engine-size-report.json 626f287920b48a6e57f934d0a5ad9aa4b053d963e558aeefb4174ca30f57fd50
run2  engine-size-report.json 626f287920b48a6e57f934d0a5ad9aa4b053d963e558aeefb4174ca30f57fd50
run1  engine-size-report.md   151d49296c34c2f29eaea2ae9d2e3218ff284afce78abf32b918ffcb7096877f
run2  engine-size-report.md   151d49296c34c2f29eaea2ae9d2e3218ff284afce78abf32b918ffcb7096877f
```

两次打包均 exit 0，四个产物哈希逐一相同，且与 §2 记录的上一轮三个产物
（`result`、`result-bash`、`engine-dryrun-fresh`）完全一致——即第 1/2/3/4 次构建
产物哈希全部相同，确定性口径在本机成立。run1 的 engine.zip 另经独立 Python
`zipfile` 校验（`EXTERNAL VERIFY PASS`：entries=31、`testzip()=None`、名称无重复且
按 UTF-8 字节序升序、`date_time==(1980,1,1,0,0,0)`、`create_system==3`、
`(external_attr>>16)==0o100644`、`flag_bits & 0x800`、extra/comment 空、manifest
`archive.sha256` 与 zip 实际摘要一致）。

复跑环境注记：本轮 Git Bash 在沙箱内无法启动（`fatal error - couldn't create signal
pipe, Win32 error 5`），故直接以 Node 调 `engine/tools/{make-dryrun-fixture,
engine-pack}.mjs`——与 `build-engine.sh` 的执行路径等价（该入口只做参数转发与
Node 版本门禁，§2 已记录两种入口产物同哈希）。验证脚本与日志在 gitignore 的
`repo/out/t4-verify/`、`repo/out/t4-run1|run2/`，不入库。

## 8. 待 T101 落地后才能确定的输入（任务 (d)）

本草案的所有可验证部分都基于**合成引擎树**；下列输入必须等 T101 定稿（真实 profile
/ bundle 清单落仓）后才能进入真实装配与 `--release` 出包：

| # | 输入 | 为什么现在定不了 | 落在哪 |
| --- | --- | --- | --- |
| 1 | **profile bundle 清单**（`dsh-mobile` profile 实际启用的 bundle 集合与顺序） | T101 未定稿；`files/bundles/dsh-mobile/`（`008f221` 之外的 t7 产物）尚未最终定版，补丁基线与 `base`/`web-app`/`dsh-mobile` 三层叠加顺序未冻结 | `files/dsh-home/profiles/dsh-mobile/cordis.yml` + `files/bundles/*/cordis.patch.yml` |
| 2 | **禁用行清单**（bundle-mobile 覆盖层 35 条禁用行及其 `文件:行` 重锚） | S-3 静态推导已给出候选（`spike/evidence/S-3-prep/`），但真机复核未开始；T101 按推导稿落地后行号需按定稿树重对 | `files/bundles/dsh-mobile/cordis.patch.yml`（t7 已按推导稿迁出） |
| 3 | **真实引擎依赖树**（`@deepseek-ai/dsh` 及生产依赖的锁定版本与补丁重放结果） | 装配 job（`js/engine` 正式脚本）尚未入仓；`npm ci --omit=dev --ignore-scripts` 的实际产物清单、`.bin` 剪枝、符号链接清理都未跑过 | release-engine.yml `build-engine` 的 TODO(T102) 步骤 |
| 4 | **dist 的干净上游产物** | CI `build-dsh-web-dist` 尚未在 Linux runner 实跑；本机参考载荷来自 S-1a dirty 工作树（`upstreamCommit=s1a-worktree-dirty-287aa4e5`），`--release` 模式显式拒绝它 | `web-dist-0.3.0-rc.4-<sha8>` artifact |
| 5 | **T001 预编译产物受控归档**（双 ABI：arm64 baseline `0cde2414…` + t2 x86_64） | t2 未落仓、t9 链接修复未落仓；clean runner 上 `engine/prebuilts/` 不存在，工作流故意硬失败 | engine.zip 的 `lib/` 段（D-3 A 内嵌口径） |

**体积口径差异说明**（任务要求以实测为准）：M1 出口引用的「前端增量 2.53 MB /
21 文件（dsh-web-frontend@0.3.0-rc.4 实测）」与本方案口径不一致，本轮在
`spike/evidence/` 未找到该数字的出处（可能是更早侦察或计划页的原始构建口径）。
本方案与出包脚本按 `dist-payload-plan.md` §2.3 的**发布载荷**口径执行：S-1a
实测 **14 文件 / 857,748 B**（`distPayloadDigest=287aa4e5…`；原始构建 20 文件
4,027,494 B，含 `.map` 与 preview 面，发布载荷已排除）。三个数字（2.53 MB/21、
4,027,494 B/20、857,748 B/14）不是同一口径，不得混用；真实发布值以 CI 从锁定
commit 干净构建后的 `dist-manifest.json` 为准。
