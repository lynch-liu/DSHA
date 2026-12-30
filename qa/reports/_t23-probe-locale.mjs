// t23 探针：枚举 engine.zip 内所有 locale/*.json 嵌套条目（名称+大小+首键）
import { execFileSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'
import zlib from 'node:zlib'

const APK = 'C:/LOCAL/DSHA/repo/out/shell-installed.apk'
const ENGINE_ZIP_ENTRY = 'assets/engine/engine.zip'

function readZipEntries(buf, prefix) {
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
    const dataStart = off + 30 + nameLen + extraLen
    out.push({ name, method, compSize, dataStart })
    off = dataStart + compSize
  }
  return out
}

const fd = fs.openSync(APK, 'r')
const apkBuf = fs.readFileSync(APK)
const entries = readZipEntries(apkBuf)
const ezEntry = entries.find((e) => e.name === ENGINE_ZIP_ENTRY)
console.log('engine.zip entry:', ezEntry?.name, 'compSize=', ezEntry?.compSize)
const ezBuf = zlib.inflateRawSync(apkBuf.subarray(ezEntry.dataStart, ezEntry.dataStart + ezEntry.compSize))
const inner = readZipEntries(ezBuf)
const loc = inner.filter((e) => /\/locale\/[a-z]{2}(?:-[A-Za-z0-9]+)?\.json$/.test(e.name))
console.log('locale 条目数:', loc.length)
for (const e of loc) {
  let data
  if (e.method === 0) data = ezBuf.subarray(e.dataStart, e.dataStart + e.compSize)
  else data = zlib.inflateRawSync(ezBuf.subarray(e.dataStart, e.dataStart + e.compSize))
  let keys = []
  try { keys = Object.keys(JSON.parse(data.toString('utf8'))) } catch { keys = ['(parse fail)'] }
  console.log(' ', e.name, '|', e.compSize, 'B | keys=', keys.length, keys.slice(0, 3).join(','))
}
fs.closeSync(fd)
