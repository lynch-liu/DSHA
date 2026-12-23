# T001-X64-t17 · x86_64 产物复核收口（native2 / t17）

补 t12/t19 体积账一直缺的 x86_64 strip/压缩三档；独立复核 c9f9772 产物身份。
基线保护：`engine/prebuilts/arm64-v8a/baseline/` 与 arm64 产物 `0cde2414…` 未动；
本目录全部为**新增样本**，不改动任何已提交证据。

## 1. 目的

1. 独立确认 `engine/prebuilts/x86_64/libnode.so` 的身份（哈希、ABI、API 分立变量）。
2. 补 x86_64 的 strip/压缩三档实测值（t12/t19 账中 x86_64 strip 档一直缺，
   U-3 双 ABI deflate 115.4–117.4 MB 是靠代理下界算的，本目录给出实测）。

## 2. 环境

- 构建机：Windows，i7-10700KF；NDK r30 `C:\Android\ndk\android-ndk-r30`
  （llvm-strip 21.0.0 / llvm-readelf 21.0.0）。
- Python 3.12（`C:\Users\ishan\.dsh\dsh-runtimes\dsh-next-primary-runtime\dependencies\python\python.exe`，
  lzma 模块做 xz-9e）。
- 产物来源：`engine/prebuilts/x86_64/libnode.so`（c9f9772 入库，140,568,104 B）。

## 3. 身份复核（全部实测）

| 项 | 实测 | 与卡面一致 |
|----|------|-----------|
| sha256 | `b497c3cc5e40ce914098db5fc10df5a40c89ea77e1ecd7d4d3a6975269b897d6` | ✅ 与 `b497c3cc…` 一致 |
| ELF 头 | ELF64 / DYN / Machine: Advanced Micro Devices X86-64 | ✅ x86_64 ABI |
| ANDROID_API | 默认 26（`--api 26` 传 configure 与 stage） | ✅ 与 APK_MIN_SDK 分立 |
| APK_MIN_SDK | 默认 31（仅 application 层，脚本注释明言不参与编译链接） | ✅ |
| elf_alignment | SHA256SUMS.json 记录 3×PT_LOAD p_align=16384；实测 raw parse 一致（`spike/evidence/T001-X64/runtime/x64-elf-alignment.txt`） | ✅ |
| SHA256SUMS.json | `files` 93 条（卡面记 66，以实测 93 为准） | 数量差异已注明 |

## 4. strip / 压缩三档（llvm-strip 21.0.0，Windows 宿主机实测）

| 档 | 命令 | 字节数 | sha256（前 16） |
|----|------|--------|------------------|
| 0 未 strip（入库本体） | — | 140,568,104 | b497c3cc5e40ce91 |
| 1 strip（默认） | `llvm-strip libnode.so` | 116,864,568 | （scratch，未入库） |
| 1' strip-unneeded | `llvm-strip --strip-unneeded` | 116,865,312 | （scratch，未入库） |
| 2 xz-9e（strip 档压缩） | `lzma.compress(preset=9\|PRESET_EXTREME)` | 26,314,648 | （scratch，未入库） |

结论：
- strip 档比未 strip 小 23,703,536 B（16.9%）；strip 与 strip-unneeded 差 744 B，
  二者等价，选默认 strip 即可。
- xz-9e 后 26.3 MB，比 arm64 档（24,372,908 B）大约 1.9 MB；双 ABI strip 合计
  229,059,536 B（arm64 112,194,968 + x86_64 116,864,568），超 plan 220 MB
  触发线 9.06 MB——U-3「stored 超线」口径的 x86_64 实测补强（此前仅代理下界）。

## 5. 可复现性

构建路径完全可复现：`bash repo/engine/build-libnode.sh x86_64`（c9f9772 入库，
ANDROID_API/APK_MIN_SDK 双变量、`.build-x86_64` 独立工作目录、`--api` 传参）。
本目录三档数值由同一入库产物在宿主机用 NDK 工具链复测得到；scratch 副本在
`repo/out/t17-x64-audit/`（gitignored），不入库。

## 6. 遗留

- 三档产物本体（stripped.so / xz）留在 scratch，未入库（体积大且可由脚本再生成）；
  数值已留档。
- 真机 16 KB 页加载仍未测（RD-12），本目录不回答该项。
