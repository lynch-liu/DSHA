// t23：全量 spec device 字段真值表（决定批量跑法）
import fs from 'node:fs'
import path from 'node:path'

const root = 'C:/LOCAL/DSHA/repo/qa'
const specs = []
for (const dir of fs.readdirSync(path.join(root, 'specs'))) {
  const dp = path.join(root, 'specs', dir)
  if (!fs.statSync(dp).isDirectory()) continue
  for (const f of fs.readdirSync(dp)) if (f.endsWith('.yml')) specs.push(path.join(dp, f))
}
for (const f of specs.sort()) {
  const txt = fs.readFileSync(f, 'utf8')
  const id = path.basename(f, '.yml').toUpperCase()
  const m = txt.match(/^device:\s*\n((?:\s+-\s+\S+\s*\n?)+)/m)
  const devs = m ? m[1].split('\n').map((l) => l.trim().replace(/^-\s*/, '')).filter(Boolean) : ['(无 device 字段)']
  const layer = (txt.match(/^layer:\s*(\S+)/m) || [])[1] || ''
  console.log(`${id}\t${layer}\t${devs.join('|')}`)
}
