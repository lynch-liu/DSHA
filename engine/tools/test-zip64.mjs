// ZIP64 round-trip test for engine-pack.mjs (t14 support): 70000 entries (>65535).
import { packZip, verifyZipBuffer } from './engine-pack.mjs'
import { writeFileSync } from 'node:fs'

const entries = []
for (let i = 0; i < 70000; i++) {
  const dirIdx = Math.floor(i / 700) // dir blocks ascend with i → whole list stays UTF-8 ascending
  const n = i % 3
  const data = n === 0 ? Buffer.alloc(64, i & 0xff)
    : n === 1 ? Buffer.from('entry-' + i + '-'.repeat(40))
    : (() => { const b = Buffer.allocUnsafe(512); for (let j = 0; j < 512; j++) b[j] = (j * 31 + 7 + i) & 0xff; return b })()
  entries.push({ path: `dir${String(dirIdx).padStart(3, '0')}/entry-${String(i).padStart(6, '0')}.bin`, data })
}

const t0 = Date.now()
const zip = packZip(entries)
const ms = Date.now() - t0
const v = verifyZipBuffer(zip.buffer, entries)
console.log(JSON.stringify({
  entries: entries.length,
  zip64: zip.zip64,
  archiveBytes: zip.buffer.length,
  verifyEntries: v.entries,
  verifyZip64: v.zip64,
  verifyRawTotal: v.rawTotal,
  packMs: ms,
}, null, 2))
if (v.entries !== entries.length || !v.zip64 || v.rawTotal !== entries.reduce((n, e) => n + e.data.length, 0)) {
  console.error('FAIL round-trip'); process.exit(1)
}

const buf = zip.buffer
writeFileSync(process.env.ZIP64_OUT || 'zip64-test.zip', buf)
const eocdAt = buf.length - 22
const locAt = eocdAt - 20
const sig = (off) => buf.readUInt32LE(off).toString(16)
console.log('tail sigs:', { eocd: sig(eocdAt), locator: sig(locAt), record: sig(Number(buf.readBigUInt64LE(locAt + 8))) })
if (sig(locAt) !== '7064b50' || sig(eocdAt) !== '6054b50') { console.error('FAIL tail'); process.exit(1) }
console.log('ZIP64 ROUND-TRIP OK')
