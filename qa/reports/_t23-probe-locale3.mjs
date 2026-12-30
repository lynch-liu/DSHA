// t23 探针：files/ 下找 web GUI 语言包（~383 键 JSON）
import fs from 'node:fs'
import zlib from 'node:zlib'

const APK = 'C:/LOCAL/DSHA/repo/out/shell-installed.apk'
const ENGINE_ZIP_ENTRY = 'assets/engine/engine.zip'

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
const ezEntry = entries.find((e) => e.name === ENGINE_ZIP_ENTRY)
const ezBuf = zlib.inflateRawSync(apkBuf.subarray(ezEntry.dataStart, ezEntry.dataStart + ezEntry.compSize))
const inner = readZipEntries(ezBuf)
const cands = inner.filter((e) => /^files\//.test(e.name) && /locale|i18n|lang/i.test(e.name) && e.compSize > 2000 && e.compSize < 200000)
console.log('files/ 语言候选:', cands.length)
for (const e of cands.slice(0, 30)) console.log(' ', e.name, '|', e.compSize, 'B')
// files 顶层
const filesTops = [...new Set(inner.filter((e) => /^files\//.test(e.name)).map((e) => e.name.split('/')[1]))]
console.log('files/ 顶层:', filesTops.join(', '))
