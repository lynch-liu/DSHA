// t23 探针：profile 插件口径核对（node_modules manifest 插件 vs package.json bundles）
import fs from 'node:fs'
import zlib from 'node:zlib'

const APK = 'C:/LOCAL/DSHA/repo/android/build/shell.apk'

function readZipEntries(buf) {
  const out = []
  let off = 0
  while (off + 4 <= buf.length) {
    const sig = buf.readUInt32LE(off)
    if (sig !== 0x04034b50) break
    const method = buf.readUInt16LE(off + 8)
    const compSize = buf.readUInt32LE(off + 18)
    const nameLen = buf.readUInt16LE(off + 26)
    const extraLen = buf.readUInt16LE(off + 28)
    const name = buf.toString('utf8', off + 30, off + 30 + nameLen)
    out.push({ name, method, compSize, dataStart: off + 30 + nameLen + extraLen })
    off = off + 30 + nameLen + extraLen + compSize
  }
  return out
}

const apkBuf = fs.readFileSync(APK)
const entries = readZipEntries(apkBuf)
const ezEntry = entries.find((e) => e.name === 'assets/engine/engine.zip')
const ezBuf = zlib.inflateRawSync(apkBuf.subarray(ezEntry.dataStart, ezEntry.dataStart + ezEntry.compSize))
const inner = readZipEntries(ezBuf)
function readInner(e) {
  const data = e.method === 0 ? ezBuf.subarray(e.dataStart, e.dataStart + e.compSize)
    : zlib.inflateRawSync(ezBuf.subarray(e.dataStart, e.dataStart + e.compSize))
  return data.toString('utf8')
}
// package.json（profile 根）
const pkg = inner.find((e) => /^files\/dsh-home\/profiles\/dsh-mobile\/package\.json$/.test(e.name))
console.log('--- profile package.json bundles ---')
try {
  const j = JSON.parse(readInner(pkg))
  console.log('bundles:', JSON.stringify(j.dsh?.profile?.bundles ?? j.bundles ?? '(无 bundles 字段)'))
} catch (e) { console.log('解析失败', e.message) }
// node_modules 顶层 manifest 插件
const nmPkgs = [...inner.filter((e) => /^files\/dsh-home\/profiles\/dsh-mobile\/node_modules\/([^/]+)\/package\.json$/.test(e.name))]
console.log('node_modules manifest 插件数:', nmPkgs.length)
for (const e of nmPkgs) {
  const m = /^files\/dsh-home\/profiles\/dsh-mobile\/node_modules\/([^/]+)\/package\.json$/.exec(e.name)
  try { const j = JSON.parse(readInner(e)); console.log(' ', m[1], j.version, j.dsh?.plugin ? '(dsh 插件)' : '') } catch { console.log(' ', m[1], '(解析失败)') }
}
