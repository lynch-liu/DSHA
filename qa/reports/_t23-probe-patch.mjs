// t23 探针：cordis.patch.yml 内 terminal/pty 相关行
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
const patch = inner.find((e) => /cordis\.patch\.yml$/.test(e.name))
console.log('patch 路径:', patch?.name)
const data = patch.method === 0 ? ezBuf.subarray(patch.dataStart, patch.dataStart + patch.compSize)
  : zlib.inflateRawSync(ezBuf.subarray(patch.dataStart, patch.dataStart + patch.compSize))
const text = data.toString('utf8')
const i = text.indexOf('terminal')
console.log('terminal 上下文:', JSON.stringify(text.slice(i - 60, i + 260)))
console.log('fallback_active 正则命中:', /terminal[\s\S]{0,200}?(disabled|降级|fallback)/i.test(text))
console.log('degraded 正则命中:', /降级|degrade|not fatal/i.test(text))
const lines = text.split('\n')
lines.forEach((l, i) => {
  if (/terminal|pty|降级|degrade|fallback|disabled/i.test(l)) console.log(String(i + 1).padStart(4), l.slice(0, 150))
})
console.log('总行数', lines.length)
