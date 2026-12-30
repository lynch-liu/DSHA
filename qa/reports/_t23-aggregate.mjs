// t23：batch 结果聚合——绿/红 + 失败键频次 + 步骤级明细
import fs from 'node:fs'
import path from 'node:path'
const root = 'C:/LOCAL/DSHA/repo/qa'
const dir = process.argv[2] || path.join(root, 'reports/t23-emulator-batch')
const cases = []
for (const d of fs.readdirSync(dir)) {
  const f = path.join(dir, d, 'result.json')
  if (!fs.existsSync(f)) continue
  const r = JSON.parse(fs.readFileSync(f, 'utf8'))
  for (const c of r.cases ?? []) {
    const failedSteps = c.steps.filter((s) => s.status === 'failed')
    const keys = {}
    for (const s of failedSteps) for (const a of s.assertions ?? []) if (!a.ok) keys[a.key] = (keys[a.key] || 0) + 1
    cases.push({ id: c.id, layer: c.layer, failed: failedSteps.length, steps: c.steps.length, keys })
  }
}
const green = cases.filter((c) => c.failed === 0)
console.log(`TOTAL ${cases.length} GREEN ${green.length} RED ${cases.length - green.length}`)
console.log('GREEN: ' + green.map((c) => c.id).join(', '))
const freq = {}
for (const c of cases) for (const [k, n] of Object.entries(c.keys)) freq[k] = (freq[k] || 0) + n
const ranked = Object.entries(freq).sort((a, b) => b[1] - a[1])
console.log('FAIL-KEY FREQ: ' + ranked.slice(0, 25).map(([k, n]) => `${k}×${n}`).join(' '))
for (const c of cases) if (c.failed) console.log(`RED ${c.failed}/${c.steps} ${c.id} :: ${Object.entries(c.keys).map(([k, n]) => k).join(',')}`)
