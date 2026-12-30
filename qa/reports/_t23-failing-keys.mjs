// t23：汇总 L3/L4 批量所有 FAIL 断言键
import fs from 'node:fs'
import path from 'node:path'

const dir = 'C:/LOCAL/DSHA/repo/qa/reports/t23-emulator-L3L4'
const keys = new Map()
for (const d of fs.readdirSync(dir)) {
  const f = path.join(dir, d, 'result.json')
  if (!fs.existsSync(f)) continue
  const r = JSON.parse(fs.readFileSync(f, 'utf8'))
  for (const c of r.cases || []) {
    for (const s of c.steps || []) {
      if (s.status !== 'failed') continue
      for (const a of s.assertions || []) {
        if (!a.ok) {
          const k = d + ' :: ' + a.key
          keys.set(k, (keys.get(k) || 0) + 1)
        }
      }
    }
  }
}
for (const [k, n] of keys) console.log(k + ' x' + n)
console.log('TOTAL distinct failing keys:', keys.size)
