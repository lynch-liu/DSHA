// t23：找 real-only specs（device 仅 real）
import fs from 'node:fs'
import path from 'node:path'
const root = 'C:/LOCAL/DSHA/repo/qa/specs'
const only = []
for (const d of fs.readdirSync(root)) {
  const dp = path.join(root, d)
  if (!fs.statSync(dp).isDirectory()) continue
  for (const f of fs.readdirSync(dp).filter((x) => x.endsWith('.yml'))) {
    const txt = fs.readFileSync(path.join(dp, f), 'utf8')
    const multi = txt.match(/^device:\s*\n((?:\s+-\s+(\S+)\s*\n?)+)/m)
    const single = txt.match(/^device:\s*\[([^\]]*)\]/m)
    const raw = multi ? multi[1] : single ? single[1] : ''
    const devs = raw.split('\n').map((s) => s.trim().replace(/^-\s*/, '').replace(/^["']|["']$/g, '')).filter(Boolean)
    if (devs.length === 1 && devs[0] === 'real') only.push(f)
  }
}
console.log(only.join('\n'))
console.log('COUNT', only.length)
