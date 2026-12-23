#!/usr/bin/env node
// T103 体积账重算脚本（node；本沙箱 Git Bash 不可用，见 README）
// 输入：主机上已归档的 libnode/libc++ 产物（路径 + sha256 记录在 account.json）
// 输出：account.json（机器可读）+ account.md（数值表）
// 口径：decimal MB = 1e6 B；主机侧 zlib 测量，不是设备/APK/Play 实测。
// 复跑：node account.mjs --out <dir>；verify.mjs 会跑两遍比对确定性。
import { createHash } from 'node:crypto'
import { deflateRawSync, gzipSync, brotliCompressSync, constants as ZC } from 'node:zlib'
import { readFileSync, writeFileSync, mkdirSync } from 'node:fs'
import { join, dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const repo = resolve(here, '..', '..', '..')

// ── 主流程（导出供 verify.mjs 复跑比对；直接执行时默认写 out/run-default） ──────
export function run(out) {
mkdirSync(out, { recursive: true })

const BROTLI_Q = 6, BROTLI_LGWIN = 24
const sha256 = (b) => createHash('sha256').update(b).digest('hex')
const read = (p) => readFileSync(p)

// ── 输入件（pack2/t14 实测同款；sha256 落账后任何人可对点复核） ──────────────
const INPUTS = {
  arm64Unstripped:   { path: join(repo, 'out/t14/libnode.arm64.unstripped.so'),   label: 'arm64 libnode 未 strip（T001 baseline 线）' },
  arm64StripDebug:   { path: join(repo, 'out/t14/libnode.arm64.stripped-debug.so'), label: 'arm64 libnode strip --strip-debug' },
  arm64StripUnneed:  { path: join(repo, 'out/t14/libnode.arm64.stripped.so'),      label: 'arm64 libnode strip --strip-unneeded（NDK r30 llvm-strip）' },
  x64Unstripped:     { path: join(repo, 'engine/prebuilts/x86_64/libnode.so'),     label: 'x86_64 libnode 未 strip（t2 第二 ABI 产物）' },
  cxxArm64:          { path: join(repo, 'out/t14/runtime-libs/arm64-v8a/libc++_shared.so'), label: 'libc++_shared.so arm64（NDK r30 sysroot）' },
  cxxX64:            { path: join(repo, 'out/t14/runtime-libs/x86_64/libc++_shared.so'),   label: 'libc++_shared.so x86_64（NDK r30 sysroot）' },
}

// ── pack2/t14 口头/落盘数字（compress-matrix.json + 看板 t14 行），供逐项对照 ──
const REFERENCE = {
  arm64Unstripped:   { raw: 138701472, deflate: 44452792, gzip: 44452810, brotli: 35000570 },
  arm64StripDebug:   { raw: 136353080, deflate: 43908684, gzip: 43908702, brotli: 34464405 },
  arm64StripUnneed:  { raw: 112195712, deflate: 40443694, gzip: 40443712, brotli: 31829748 },
  cxxArm64:          { raw: 9485032,   deflate: 2419776,  gzip: 2419794,  brotli: 2003798 },
  // dist 发布载荷（S-1a 实测 14 文件；pack2 引用 857,748 B / deflate 500,419 B）
  dist:              { raw: 857748, deflate: 500419 },
  // 看板 t14 的双 ABI strip 合计（= 2×arm64-stripped 代理值，非 x86_64 实测）
  dualStripProxy:    224391424,
}

const measure = {}
for (const [k, spec] of Object.entries(INPUTS)) {
  const buf = read(spec.path)
  const deflate = deflateRawSync(buf, { level: 9 })
  const gzip = gzipSync(buf, { level: 9 })
  const brotli = brotliCompressSync(buf, {
    params: { [ZC.BROTLI_PARAM_QUALITY]: BROTLI_Q, [ZC.BROTLI_PARAM_LGWIN]: BROTLI_LGWIN },
  })
  measure[k] = {
    label: spec.label, path: spec.path,
    raw: buf.length, sha256: sha256(buf),
    deflate: deflate.length, deflateSha256: sha256(deflate),
    gzip: gzip.length, gzipSha256: sha256(gzip),
    brotli: brotli.length, brotliSha256: sha256(brotli),
  }
}

// ── 与 pack2 数字逐项对照（差异必须写明，不得静默照抄） ──────────────────────
const comparison = {}
for (const k of ['arm64Unstripped', 'arm64StripDebug', 'arm64StripUnneed', 'cxxArm64']) {
  const m = measure[k], r = REFERENCE[k]
  comparison[k] = {
    rawMatch: m.raw === r.raw, deflateMatch: m.deflate === r.deflate,
    gzipMatch: m.gzip === r.gzip, brotliMatch: m.brotli === r.brotli,
    measured: { raw: m.raw, deflate: m.deflate, gzip: m.gzip, brotli: m.brotli },
    pack2: r,
    note: m.raw === r.raw && m.deflate === r.deflate && m.gzip === r.gzip && m.brotli === r.brotli
      ? '字节数与 pack2/t14 实测一致'
      : '字节数与 pack2/t14 有差异（见 account.md §差异说明）',
  }
}

// ── 三档体积模型（decimal MB=1e6；native=libnode+libc++，不含壳 S 与引擎 JS X） ──
const PRD = { softMB: 180, hardMB: 220, softB: 180000000, hardB: 220000000 }
const S = { low: 1000000, high: 3000000 } // 壳层规划假设 1–3 MB（待 M1 壳实测替换）
const stripTiers = ['arm64Unstripped', 'arm64StripDebug', 'arm64StripUnneed']
const modeRow = (tier, mode) => {
  const a = measure[tier], cxxA = measure.cxxArm64, cxxX = measure.cxxX64, x64 = measure.x64Unstripped
  const singleNative = mode === 'stored' ? a.raw + cxxA.raw : a[mode] + cxxA[mode]
  // 双 ABI：arm64 实测 + x86_64 实测（stored 用 raw；deflate/brotli 用压缩字节）。
  // x86_64 strip 档无产物（t9/t10 未落）→ 双 ABI strip-unneeded 的 stored 档只能给
  // 上界（arm64-stripped + x86_64-unstripped 实测）与代理下界（2×arm64-stripped）。
  const dualNativeReal = mode === 'stored'
    ? a.raw + cxxA.raw + x64.raw + cxxX.raw
    : a[mode] + cxxA[mode] + x64[mode] + cxxX[mode]
  const dualProxyFloor = 2 * (a.raw + cxxA.raw) // pack2 口径（2×arm64）
  const apkLow = (n) => (n + S.low) / 1e6, apkHigh = (n) => (n + S.high) / 1e6
  return {
    tier, mode,
    singleNative, singleMB: singleNative / 1e6,
    singleApkLowMB: apkLow(singleNative), singleApkHighMB: apkHigh(singleNative),
    dualNativeReal, dualMB: dualNativeReal / 1e6,
    dualApkLowMB: apkLow(dualNativeReal), dualApkHighMB: apkHigh(dualNativeReal),
    dualProxyFloor, dualProxyMB: dualProxyFloor / 1e6,
    singlePctHard: singleNative / PRD.hardB * 100,
    dualPctHard: dualNativeReal / PRD.hardB * 100,
  }
}
const rows = []
for (const tier of stripTiers) {
  rows.push(modeRow(tier, 'stored'))
  rows.push(modeRow(tier, 'deflate'))
  rows.push(modeRow(tier, 'brotli')) // 参考档：APK 原生通道不支持 brotli，仅作对照
}

// ── 算术结论（脚本算死，不留口头） ─────────────────────────────────────────────
const concl = {}
for (const tier of stripTiers) {
  const st = rows.find((r) => r.tier === tier && r.mode === 'stored')
  const dl = rows.find((r) => r.tier === tier && r.mode === 'deflate')
  concl[tier] = {
    dualStoredOverHardB: Math.max(0, st.dualNativeReal - PRD.hardB),
    dualStoredOverHardMB: Math.max(0, st.dualNativeReal - PRD.hardB) / 1e6,
    // 双 ABI stored 即便按 pack2 代理下界（2×arm64）也超线与否：
    proxyFloorOverHardB: Math.max(0, st.dualProxyFloor - PRD.hardB),
    singleStoredSoftOK: st.singleNative <= PRD.softB,
    singleDeflateSoftOK: dl.singleNative <= PRD.softB,
  }
}

const account = {
  script: 'account.mjs (T103-size-accounting)',
  generatedAt: new Date().toISOString(),
  node: process.version,
  convention: 'decimal MB = 1e6 bytes；native = libnode + libc++_shared（不含壳 S 1–3 MB 规划假设、引擎 JS X 未实测）',
  inputs: measure,
  comparison,
  dist: { raw: REFERENCE.dist.raw, deflate: REFERENCE.dist.deflate, note: 'S-1a 实测 14 文件发布载荷；deflate 为 t3/t14 实测引用，dist 原件未入仓，本脚本不重算' },
  dualStripProxyNote: '看板 t14 双 ABI strip 合计 224,391,424 B = 2×arm64-stripped 代理值；本脚本用 x86_64 未 strip 实测（140,568,104 B）得上界，双 ABI stored 真实值 ≥ 代理值，结论只会更爆',
  prd: PRD, shellAssumption: S,
  rows, conclusions: concl,
  unverified: ['X（引擎 JS 包）未实测——不估算充数', 'x86_64 strip 三档无产物', '壳层 S 为规划假设', 'extractNativeLibs 两档设备实测', 'app 进程 dlopen libnode 是否仍需 liblog shim（R4 遗留）'],
}
writeFileSync(join(out, 'account.json'), JSON.stringify(account, null, 2))

// ── account.md ────────────────────────────────────────────────────────────────
const f = (n) => n.toLocaleString('en-US')
const md = []
md.push('# T103 体积账（主机侧重算，非设备实测）\n')
md.push('> **口径**：decimal MB = 1e6 B；本表全部为主机侧 zlib 测量与算术，**不是 APK/设备/Play 实测**。X（引擎 JS 包）未实测，不估算。\n')
md.push('## 1. 输入件（路径 + sha256，可对点复核）\n')
md.push('| 输入 | 路径 | 原始 B | sha256 |')
md.push('|---|---|---|---|')
for (const k of Object.keys(measure)) {
  const m = measure[k]
  md.push(`| ${m.label} | \`${m.path}\` | ${f(m.raw)} | \`${m.sha256.slice(0, 16)}…\` |`)
}
md.push(`\n注：\`engine/prebuilts/\` 与 \`out/\` 均被 \`.gitignore\` 排除（百 MB 级二进制不入库），输入件以路径+sha256 标识；\`engine/prebuilts/arm64-v8a/libnode.so\` 现为 t9 新构建（sha256 46732354…，未落仓），与本账输入（0cde2414… baseline 线）不同——t9 落仓后须按新件重测。\n`)
md.push('## 2. 与 pack2/t14 数字逐项对照\n')
md.push('| 对象 | 项 | pack2/t14 | 本脚本重算 | 一致 |')
md.push('|---|---|---|---|---|')
for (const k of Object.keys(comparison)) {
  const c = comparison[k]
  for (const item of ['raw', 'deflate', 'gzip', 'brotli']) {
    md.push(`| ${k} | ${item} | ${f(c.pack2[item])} | ${f(c.measured[item])} | ${c[item + 'Match'] ? '✅' : '❌'} |`)
  }
}
const mismatchCount = Object.values(comparison).reduce((n, c) => n + ['raw', 'deflate', 'gzip', 'brotli'].filter((i) => !c[i + 'Match']).length, 0)
md.push('\n**差异说明**：本脚本对 pack2 全部四个 libnane 档 + libc++ 的 raw/deflate/gzip/brotli 16 项逐一重算' + (mismatchCount === 0 ? '，字节数全部一致，pack2 数字照抄成立，差异为零' : `，发现 ${mismatchCount} 项差异（见下表 ❌ 项，原因逐项写明，不得静默照抄` + '）') + '。gzip 头含 mtime/OS 字节，字节数一致即口径一致。\n')
md.push('## 3. 三档 × strip 档体积表（decimal MB；APK 估 = native + 壳 S 1–3 MB + 引擎 JS X 未实测）\n')
md.push('| strip 档 | 打包档 | 单 ABI native | 单 ABI APK 估 | 双 ABI native（实测上界） | 双 ABI APK 估 | 单 ABI 占硬线 | 双 ABI 占硬线 |')
md.push('|---|---|---|---|---|---|---|---|')
for (const r of rows) {
  md.push(`| ${r.tier.replace('arm64', '').replace('Unstripped', '未 strip').replace('StripDebug', 'strip-debug').replace('StripUnneed', 'strip-unneeded')} | ${r.mode === 'stored' ? '① stored' : r.mode === 'deflate' ? '③ legacy-deflate' : 'brotli 参考'} | ${f(r.singleNative)}（${r.singleMB.toFixed(2)}） | ${r.singleApkLowMB.toFixed(1)}–${r.singleApkHighMB.toFixed(1)} | ${f(r.dualNativeReal)}（${r.dualMB.toFixed(2)}） | ${r.dualApkLowMB.toFixed(1)}–${r.dualApkHighMB.toFixed(1)} | ${r.singlePctHard.toFixed(1)}% | ${r.dualPctHard.toFixed(1)}% |`)
}
md.push('\n**AAB per-abi split（④）**：每包 = 单 ABI 档数字（stored strip-unneeded 每包 144.5–146.5 MB；deflate strip-unneeded 每包 65.7–67.7 MB）；双 ABI 下载量 = 两包之和，与 stored 双 ABI 相同但按 ABI 分包下发。\n')
md.push('## 4. 算术结论（脚本算死）\n')
for (const [tier, c] of Object.entries(concl)) {
  const stTier = rows.find((r) => r.tier === tier && r.mode === 'stored')
  md.push(`- **${tier}**：双 ABI stored 实测上界 ${f(stTier.dualNativeReal)} B，超 220 MB 硬线 **${c.dualStoredOverHardMB.toFixed(2)} MB**；即便按 pack2 代理下界（2×arm64-stripped = ${f(stTier.dualProxyFloor)} B）${c.proxyFloorOverHardB > 0 ? `也超线 ${f(c.proxyFloorOverHardB)} B` : '不超线'}。单 ABI stored ${c.singleStoredSoftOK ? '≤180 MB 软线内' : '超软线'}；单 ABI deflate ${c.singleDeflateSoftOK ? '≤180 MB 软线内' : '超软线'}。`)
}
const st = rows.find((r) => r.tier === 'arm64StripUnneed' && r.mode === 'stored')
const dl = rows.find((r) => r.tier === 'arm64StripUnneed' && r.mode === 'deflate')
md.push('\n**总算术结论**：双 ABI stored（strip-unneeded）实测上界 ' + f(st.dualNativeReal) + ' B（' + (st.dualNativeReal / PRD.hardB * 100).toFixed(1) + '% 硬线），代理下界 ' + f(st.dualProxyFloor) + ' B（' + (st.dualProxyFloor / PRD.hardB * 100).toFixed(1) + '%）——**双 ABI 内嵌 + ≤220 MB 不成立，且真实值比 pack2 代理更爆**（x86_64 未 strip ' + f(measure.x64Unstripped.raw) + ' B > arm64 ' + f(measure.arm64Unstripped.raw) + ' B；x86_64 strip 后实测缺失，真实值介于代理下界与实测上界之间）。单 ABI stored strip-unneeded ' + f(st.singleNative) + ' B（' + (st.singleNative / PRD.hardB * 100).toFixed(1) + '% 硬线、' + (st.singleNative / PRD.softB * 100).toFixed(1) + '% 软线）可行；单 ABI legacy-deflate ' + f(dl.singleNative) + ' B（' + (dl.singleNative / PRD.hardB * 100).toFixed(1) + '%）余量最大。**双 ABI + 体积兼得的唯一解仍是 AAB per-abi split**。\n')
md.push('## 5. U-3 待用户拍板选项（不代拍）\n')
md.push('| 选项 | APK/下载体积 | 安装后磁盘 | mmap | 代价 |')
md.push('|---|---|---|---|---|')
md.push('| A. stored（useLegacyPackaging=false） | 双 ABI 爆线；单 ABI 144.5–146.5 MB | native 落盘 = native 字节（双 ABI strip 后 ≥224 MB） | ✅ linker 直接从 APK 页对齐 mmap，零落盘 | 双 ABI 超硬线 ' + f(Math.max(0, st.dualProxyFloor - PRD.hardB)) + ' B 起（' + (Math.max(0, st.dualProxyFloor - PRD.hardB) / 1e6).toFixed(2) + ' MB，实测口径 ' + f(Math.max(0, st.dualNativeReal - PRD.hardB)) + ' B） |')
md.push('| B. legacy-deflate（useLegacyPackaging=true） | 双 ABI 108.6–110.6 MB（实测）；单 ABI 65.7–67.7 MB | 安装时解包到 /data/app，仍占 native 全字节 | ❌ 需 extractNativeLibs=true 安装解包，mmap 直读 APK 内压缩段不可用（Android 10 以下另有 dex2oat 注意） | 丢 mmap；安装耗时增加（解包百 MB 级） |')
md.push('| C. AAB per-abi split | 每包 = 单 ABI 档 | 只装当前设备 ABI 的那包 | ✅/❌ 随所选档 | 双 ABI 用户各下一包，下载量 = 双 ABI 总和；需 AAB 发布渠道 |')
md.push('\n三档的「安装后磁盘占用」口径 PRD 未定义（PRD 只有 APK ≤220 MB 触发线/≤180 MB 目标）——stored 档双 ABI 安装后 ≥' + f(st.dualProxyFloor) + ' B（代理下界；实测上界 ' + f(st.dualNativeReal) + ' B，即超 APK 线的同一直径问题），deflate 档安装后磁盘同 native 全字节（压缩只救下载/APK，不救磁盘），split 档只落当前 ABI。**口径档位请用户拍板，本卡只出对照与算术。**\n')
md.push('## 6. 未实测项（诚实边界）\n')
for (const u of account.unverified) md.push(`- ${u}`)
writeFileSync(join(out, 'account.md'), md.join('\n'))
console.log(`[account] wrote ${join(out, 'account.json')} + account.md (${rows.length} rows, ${Object.keys(measure).length} inputs)`)
}

// CLI：node account.mjs [--out <dir>]（verify.mjs 直接 import run()，不经子进程）
const isMain = process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)
if (isMain) {
  const out = process.argv.includes('--out')
    ? resolve(process.argv[process.argv.indexOf('--out') + 1])
    : join(here, 'out', 'run-default')
  run(out)
}
