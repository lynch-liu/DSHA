// t23：查指定用例的 device 车道
import fs from 'node:fs'
import path from 'node:path'
const root = 'C:/LOCAL/DSHA/repo/qa'
const specOf = new Map()
for (const dir of fs.readdirSync(path.join(root, 'specs'))) {
  const dp = path.join(root, 'specs', dir)
  if (!fs.statSync(dp).isDirectory()) continue
  for (const f of fs.readdirSync(dp)) if (f.endsWith('.yml')) specOf.set(path.basename(f, '.yml'), path.join(dp, f))
}
for (const id of process.argv.slice(2)) {
  const spec = specOf.get(id)
  if (!spec) { console.log(id, 'NOT FOUND'); continue }
  const t = fs.readFileSync(spec, 'utf8')
  const m = t.match(/^device:\s*\n((?:\s+-\s+(\S+)\s*\n?)+)/m) || t.match(/^device:\s*\[([^\]]*)\]/m)
  console.log(id, '=>', (m ? m[1] : '?').split('\n').map((s) => s.trim()).filter(Boolean).join(','))
}
