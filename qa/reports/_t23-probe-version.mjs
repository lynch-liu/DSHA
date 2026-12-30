// t23 探针：dshmarket 版本口径定位（cordis.patch.yml / cordis.yml / package.json）
import fs from 'node:fs'
import zlib from 'node:zlib'

const APK = 'C:/LOCAL/DSHA/repo/out/shell-installed.apk'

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

// cordis.patch.yml 全文（找版本行）
const patch = inner.find((e) => /cordis\.patch\.yml$/.test(e.name))
console.log('--- cordis.patch.yml 头部 ---')
console.log(readInner(patch).slice(0, 600))
const cordis = inner.find((e) => /^cordis\.yml$/.test(e.name) || /(^|\/)cordis\.yml$/.test(e.name))
if (cordis) console.log('--- cordis.yml 头部 ---', readInner(cordis).slice(0, 300))
// dshmarket 插件 package.json
const mkt = inner.filter((e) => /dshmarket\/package\.json$/.test(e.name))
for (const e of mkt) console.log('--- dshmarket package.json ---', readInner(e).slice(0, 300))
