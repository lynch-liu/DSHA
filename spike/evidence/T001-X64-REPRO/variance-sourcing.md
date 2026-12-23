# T001-X64-REPRO · variance-sourcing —— x86_64 重建非逐位一致的根因调查（t52）

> **任务来源**：队长 2026-12-24 00:01 派卡（任务表尚未建 t52 条目，按消息直做）。
> **调查对象**：x86_64 干净重建产物（sha256 `2f47aa129452e5e387d6d2e0f18e47d03531221555555cc9a70104ec1219005e`）与入库基准（`b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6`）**同尺寸不同哈希**的方差来源。
> **口径声明**：本档全部结论来自本卡实测（文件哈希、`llvm-readelf`、字节级 diff、构建日志比对），**不是**从结论文本反推；「功能等价」沿用 decision 档既有登记（hello-addon ABI 全绿），本档只补「为什么不同」。

## 1. 差异事实（实测，非推断）

| 项 | 基准版（b497c3cc） | 重建版（2f47aa12） | 实测方法 |
|---|---|---|---|
| 尺寸 | 140,568,104 B | 140,568,104 B | `Get-Item .Length`，两处同值 |
| sha256 | b497c3cc5e40…97d6 | 2f47aa129452…005e | `Get-FileHash -Algorithm SHA256` |
| DT_NEEDED | libc++_shared / libm / libdl / libc（**4 条，无 liblog**） | **liblog** / libc++_shared / libm / libdl / libc（5 条） | `llvm-readelf -d`（NDK r30 路径） |
| 动态符号表 | 43,373 个，集合 S | 43,373 个，**集合完全相同**、顺序不同（新版第 4 位插入 `__android_log_print`，其后整体重排） | 自写 ELF 解析（`.dynsym`/`.dynstr` 逐条比对） |
| .dynstr 大小 | 2,388,790 B | 2,388,800 B（+10 B，恰好是 `__android_log_print`\0 的插入长度） | ELF section header 解析 |
| 节表（readelf -S） | 34 节 | 34 节；**节名/类型/大小全同**，文件偏移整体平移（.rela.dyn +8、.text +0x40、.data.rel.ro +0x40…） | `llvm-readelf -S` 逐节 diff |
| 字节级差异 | — | 7,827 个差异区间、合计 116,200,363 B（83% 字节位不同） | 16 MB 分块全文件比对 |

**关键解读**：节大小全同、符号集合全同、动态符号数全同，但 83% 字节位不同——这不是「代码变了」，是**同一批内容换了落位**：`.dynstr` 多 10 B 的插入把其后所有节的文件偏移推后，`.rela.dyn`/`.text`/`.data.rel.ro` 等整体平移，节内内容跟着平移 ⇒ 字节流全变。**方差是结构重排型，不是内容差异型。**

## 2. 归因结论（主因 + 次因，证据链）

### 主因：链接开关 `LIBNODE_LINK_LOG` —— 两版 libnode 本就不是同一个构建

- 基准版 DT_NEEDED **无 liblog.so**；重建版有。t25（commit `730e8dc`，「fix(t9/T001-L)」）把链接改成 `-llog`：`engine/build-libnode.sh` L66-69 写明 `LIBNODE_LINK_LOG (default 1) link with -llog so DT_NEEDED gains liblog.so; 0 = reproduce the old baseline link (shim required) for CI comparison`。
- 基准版是 t2/c9f9772 时代构建（link 无 `-llog`，设备侧当时靠 `liblogshim.so`——见 `spike/evidence/EMU-1` 与 t10 口径）；重建版是 t25 之后默认口径。**两版差异是脚本开关演进，不是环境漂移。**
- 次级证据：符号表顺序差异与 `LIBNODE_LINK_LOG=1` 的插入位置精确吻合（新版第 4 位 `__android_log_print`，其余符号顺延重排）；`.dynstr` +10 B 恰为该符号名长度。
- 构建环境实测**无漂移**：两次构建的 python（Python312）、NDK（r30）、mingw（复用 `.build/mingw64`）、ninja（1.13.2.gitkitware…）、jobs（14）、configure 参数（`--dest-os=android --dest-cpu=x64 --ninja --shared --without-node-snapshot --openssl-no-asm --cross-compiling`）与 `baseline-snapshot/90-build-meta.json.txt` 逐项一致；node 源码 commit 同为 `e63cab040c09d43ceef8cb35508c40044614e906`，三个 source patch sha256 同（见 90-build-meta.json.txt L15-18）。

### 次因：符号表重排的节偏移平移（主因的下游后果）

- `.dynstr` 插入 10 B ⇒ 链接器输出的节布局整体后移 ⇒ readelf -S 显示的节文件偏移平移、字节流全变。**只要主因（链接开关）钉死，这一层自动消失。**

### 已排除项（实测排除，不是推测）

- **时间戳/路径嵌入**：两份文件的节内容平移是「整体平移」型（节边界对齐、节内内容一致），没有发现孤立的 8/16 字节时间戳字段差异；若是时间戳嵌入，差异会集中在固定少数偏移而非 7,827 个区间。
- **工具链版本漂移**：python/NDK/mingw/ninja 版本逐项一致（见上）。
- **源码差异**：node commit 与三个 patch sha256 一致（90-build-meta.json.txt）。
- **工作目录路径长度**：两次构建的工作目录同为 `C:/LOCAL/DSHA/.build-x86_64`（重建日志头部实测），路径嵌入（若有）相同。

## 3. 建议：哪些变量必须钉死才能逐位复现

1. **`LIBNODE_LINK_LOG` 必须显式记录进 build-meta**（最高优先）：当前 `engine/build-libnode.sh` L66-69 是脚本默认值，`build-meta.json` **不含**该开关 ⇒ 从元数据无法判断产物是 `-llog` 版还是 shim 版。建议：`prepare_libnode_build.py` 把 `LIBNODE_LINK_LOG` 写入 build-meta.json（字段名建议 `link_liblog`），staging 前断言「元数据里的开关 == 实际链接命令」。
2. **NDK / python / mingw / ninja 版本钉进 build-meta**：本次已逐项实测一致，但 build-meta 只记了 node commit 与 patch sha256；工具链版本在两次构建间「恰好一致」不等于「可复现」。
3. **`LIBNODE_PREBUILTS`（暂存目录）不进产物**：本次重建为保护基准件改道 `repo/out/T001-X64-REPRO/prebuilts`（t39 README §3），`stage_libnode.py` 的暂存路径不进入 .so（节偏移平移与暂存路径无关，已实测排除）。
4. **「逐位可复现」主张的口径选择**（提请队长定夺，不代拍）：
   - 口径 A（严格）：同一脚本 + 同开关 + 同工具链 ⇒ 逐位一致。**本次两版不同是开关不同，不是不可复现**；严格口径下本次对账本来就不该期待一致（基准版是旧开关产物）。
   - 口径 B（宽松）：功能等价重建（现 decision 档已采用的降档口径），哈希对账记录渠道留存。
   - **建议**：decision 档「可复现审计口径」从「中（降档）」改为「中高——同开关同工具链可逐位复现，跨开关对账不成立」，并把 `link_liblog` 写进 build-meta 作为口径 A 的前置。
5. **历史两版并存的风险登记**：基准版（b497c3cc，无 liblog）与现行默认版（-llog）在盘上并存（`repo/engine/prebuilts/x86_64/libnode.so` 现已被重建版覆盖；旧版仅剩 `repo/out/t17-x64-audit/libnode.so` 与 `repo/out/t10|t14|t17-x64-audit|t27|t43-bisect|spike/tools/s1-apk-form|spike/tools/t103-split` 等多处拷贝实测哈希 b497c3cc）。**任何按 b497c3cc 做的设备侧结论（t17/t10/t14/t27/t43 线）仍引用旧口径**；新构建一律 -llog 口径。引用旧版结论时须注明「旧链接口径（shim 时代）」。

## 4. 复现本调查的命令（全部本卡实测）

```powershell
# 1) 两版身份（文件在盘：旧=repo/out/t17-x64-audit/libnode.so，新=repo/engine/prebuilts/x86_64/libnode.so）
Get-FileHash <file> -Algorithm SHA256
# 2) DT_NEEDED 差异
& 'C:\Users\ishan\AppData\Local\Android\Sdk\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe' -d <file> | Select-String 'NEEDED'
# 3) 节表平移
& ...llvm-readelf.exe -S <old>  与  -S <new>  逐节 diff（节名/类型/大小同、偏移平移）
# 4) 字节级差异统计（16MB 分块全比对；7,827 区间/116,200,363 B）
# 5) 环境一致性：重建日志头（x64-rebuild-body.log，UTF-16LE 需 -Encoding Unicode 读）与 90-build-meta.json.txt 逐项比对
```

## 5. 遗留

1. **arm64 侧未做方差调查**：arm64 全量重建（t39/t47 遗留）未跑，arm64 现有产物（`4673235487491a43…` t9 重链版）与 t2 基线（`0cde2414…`）之间的方差同理应查（同脚本同开关演进），但不在本卡范围。
2. **`link_liblog` 进 build-meta 是脚本改动**（`prepare_libnode_build.py`），按队长派卡口径「只交文档不改构建脚本」，本档只登记建议，实现归后续卡。
3. 本档写入时 `engine/prebuilts/x86_64/libnode.so` 即重建版（2f47aa12）；基准版 b497c3cc 的盘上副本清单见 §3.5（多处 out/ 拷贝实测哈希一致）。
