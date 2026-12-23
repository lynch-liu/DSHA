#!/usr/bin/env node
// T103 验收脚本：跑两遍 account.mjs（不同输出目录），比对除 generatedAt 外的全部字段；
// 再对 pack2 引用数字做 sanity 断言（脚本内嵌 REFERENCE 与落盘 out/t14/compress-matrix.json 对点）。
// 用法：node verify.mjs
import { readFileSync } from 'node:fs'
import { join, dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { run as accountRun } from './account.mjs'

const here = dirname(fileURLToPath(import.meta.url))
const repo = resolve(here, '..', '..', '..')
const out1 = join(here, 'out', 'verify-1')
const out2 = join(here, 'out', 'verify-2')
const strip = (o) => { const c = JSON.parse(JSON.stringify(o)); delete c.generatedAt; return c }

accountRun(out1); accountRun(out2)
const A = JSON.parse(readFileSync(join(out1, 'account.json'), 'utf8'))
const B = JSON.parse(readFileSync(join(out2, 'account.json'), 'utf8'))
const eq = JSON.stringify(strip(A)) === JSON.stringify(strip(B))
console.log(`[verify] two runs identical (excl. generatedAt): ${eq ? 'PASS' : 'FAIL'}`)

// 与 pack2 落盘 compress-matrix.json 对点（pack2 产物未入库，从 out/t14 读取）
const cm = JSON.parse(readFileSync(join(repo, 'out', 't14', 'compress-matrix.json'), 'utf8')).results
const pairs = [
  ['arm64Unstripped', cm['arm64.unstripped'], 'arm64 unstripped'],
  ['arm64StripDebug', cm['arm64.strip-debug'], 'arm64 strip-debug'],
  ['arm64StripUnneed', cm['arm64.strip-unneeded'], 'arm64 strip-unneeded'],
  ['cxxArm64', cm['cxx.arm64.ndk-r30'], 'libc++_shared arm64'],
]
let ok = eq
for (const [key, ref, label] of pairs) {
  const m = A.inputs[key]
  const shaOK = m.sha256 === ref.inputSha256
  if (!shaOK) ok = false
  console.log(`[verify] ${label} inputSha256 ${m.sha256.slice(0, 12)}… vs pack2 ${ref.inputSha256.slice(0, 12)}… ${shaOK ? 'PASS' : 'FAIL'}`)
  const checks = [
    ['raw', m.raw, ref.inputBytes],
    ['deflate', m.deflate, ref.deflateRawLevel9.bytes],
    ['gzip', m.gzip, ref.gzipLevel9Mtime0.bytes],
    ['brotli', m.brotli, ref.brotliQ6Lgwin24.bytes],
  ]
  for (const [item, got, want] of checks) {
    const pass = got === want
    if (!pass) ok = false
    console.log(`[verify] ${label} ${item}: ${got} vs pack2 ${want} ${pass ? 'PASS' : 'FAIL'}`)
  }
}

// 算术结论 sanity：双 ABI stored 上界必须 ≥ pack2 代理下界（x86_64 未 strip 实测）
const st = A.rows.find((r) => r.tier === 'arm64StripUnneed' && r.mode === 'stored')
const proxyOK = st.dualNativeReal >= st.dualProxyFloor
if (!proxyOK) ok = false
console.log(`[verify] dual stored real upper bound ${st.dualNativeReal} >= proxy floor ${st.dualProxyFloor}: ${proxyOK ? 'PASS' : 'FAIL'}`)

console.log(`[verify] RESULT: ${ok ? 'ALL PASS' : 'FAILURES PRESENT'}`)
process.exit(ok ? 0 : 1)
