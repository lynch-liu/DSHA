// t23：t19 基线 vs batch10 对比（回归判定）
import fs from 'node:fs'
import path from 'node:path'
const root = 'C:/LOCAL/DSHA/repo/qa'
function agg(dir) {
  const out = {}
  for (const d of fs.readdirSync(path.join(root, dir))) {
    const f = path.join(root, dir, d, 'result.json')
    if (!fs.existsSync(f)) continue
    const r = JSON.parse(fs.readFileSync(f, 'utf8'))
    const c = r.cases[0]
    const keys = []
    for (const s of c.steps) for (const a of s.assertions || []) if (!a.ok) keys.push(a.key)
    out[d] = { failed: c.steps.filter((s) => s.status === 'failed').length, keys }
  }
  return out
}
const t19 = agg('reports/t19-emulator-L3L4')
const b10 = agg('reports/t23-emulator-batch')
let reg = 0, newr = 0, fixed = 0
const lines = []
for (const id of Object.keys(b10)) {
  const a = t19[id], b = b10[id]
  if (!a) { lines.push(`NEW-IN-B10 ${id}`); continue }
  const aRed = a.failed > 0, bRed = b.failed > 0
  if (aRed && !bRed) { fixed++; lines.push(`FIXED ${id}`) }
  else if (!aRed && bRed) { reg++; lines.push(`REGRESSED ${id} :: ${b.keys.join(',')}`) }
  else if (aRed && bRed) {
    const still = b.keys.filter((k) => a.keys.includes(k)).length
    lines.push(`STILL-RED ${id} (${still}/${b.keys.length} 同键) :: ${b.keys.slice(0, 4).join(',')}`)
  } else lines.push(`GREEN ${id}`)
}
console.log(`t19=${Object.keys(t19).length} b10=${Object.keys(b10).length} FIXED=${fixed} REGRESSED=${reg}`)
console.log(lines.join('\n'))
