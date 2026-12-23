// t27 体积账：对照 PRD ≤180MB 软线 / plan >220MB 触发线（U-1 双 ABI 同进首发）
const zipBytes = 24108644
const zipRaw = 88154452
const arm64 = { libnode: 112194968, libcxx: 9485032 }
const x64 = { libnode: 116864568, libcxx: 9091400 }
const MB = 1_000_000
const MiB = 1_048_576
const fmt = (b) => `${(b / MB).toFixed(2)} MB (${(b / MiB).toFixed(2)} MiB)`
const lib = (o) => o.libnode + o.libcxx
const dualLib = lib(arm64) + lib(x64)
const rows = [
  ['① 单 ABI arm64（lib/ store 不压缩）', lib(arm64) + zipBytes, '可行：<180MB 软线'],
  ['② 双 ABI（lib/ store 不压缩，U-1 口径）', dualLib + zipBytes, '超触发线'],
  ['③ 单 ABI arm64 + lib/ 也 deflate-9（等效 t9 压缩口径 38,806,718 B）', 38806718 + lib(arm64) - arm64.libnode + zipBytes, '可行但破坏 16KB 对齐页'],
]
for (const [name, b, verdict] of rows) {
  const over180 = b - 180 * MB, over220 = b - 220 * MB
  console.log(name)
  console.log(`  合计 ${fmt(b)} | 超180软线 ${over180 > 0 ? '+' + fmt(over180) : '未超'} | 超220触发线 ${over220 > 0 ? '+' + fmt(over220) : '未超'} | ${verdict}`)
}
console.log('\n明细')
console.log(`engine.zip（assets/engine/ 内嵌，APK 构建时 assets 再压缩）: ${fmt(zipBytes)}（原始 ${fmt(zipRaw)}，压缩率 72.65%）`)
console.log(`lib/ arm64-v8a: libnode(stripped) ${fmt(arm64.libnode)} + libc++_shared ${fmt(arm64.libcxx)} = ${fmt(lib(arm64))}`)
console.log(`lib/ x86_64: libnode(stripped) ${fmt(x64.libnode)} + libc++_shared ${fmt(x64.libcxx)} = ${fmt(lib(x64))}`)
console.log(`双 ABI lib/ 合计: ${fmt(dualLib)}（APK >220MB 触发线的直接来源）`)
console.log(`双 ABI strip 合计（仅 libnode）: ${fmt(arm64.libnode + x64.libnode)}`)
console.log(`单 ABI arm64 合计（lib/+assets）: ${fmt(lib(arm64) + zipBytes)}`)
console.log(`单 ABI x86_64 合计（lib/+assets）: ${fmt(lib(x64) + zipBytes)}`)
console.log(`壳/SDK/其他（估）: ~10–20 MB（估，待壳层 t27 实测）`)
console.log(`assets/engine/ 额外件（manifest+sha+报告）: 8,934 B（实测 apk-embed manifest）`)
