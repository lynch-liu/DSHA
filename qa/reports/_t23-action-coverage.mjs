// t23：核对 spec action 参数键 vs emulator.mjs 派发覆盖
import fs from 'node:fs'
import path from 'node:path'
import { execFileSync } from 'node:child_process'

const root = 'C:/LOCAL/DSHA/repo/qa'
const driver = fs.readFileSync(path.join(root, 'engine/src/drivers/emulator.mjs'), 'utf8')
const specs = []
for (const dir of fs.readdirSync(path.join(root, 'specs'))) {
  const dp = path.join(root, 'specs', dir)
  if (!fs.statSync(dp).isDirectory()) continue
  for (const f of fs.readdirSync(dp)) if (f.endsWith('.yml')) specs.push(path.join(dp, f))
}

// 极简 YAML 步骤抽取：找 action 步的 params 行（key: value 形式）
const paramKeys = new Map() // key -> [case files]
for (const f of specs) {
  const txt = fs.readFileSync(f, 'utf8')
  const id = path.basename(f, '.yml')
  let inAction = false
  for (const line of txt.split('\n')) {
    if (/^\s*-\s+id:\s*s\d+/.test(line)) { inAction = false; continue }
    if (/type:\s*action/.test(line)) { inAction = true; continue }
    if (inAction && /^\s+(\w+):\s*\S/.test(line)) {
      const k = line.trim().split(':')[0]
      if (k === 'id' || k === 'type' || k === 'expect' || k === 'note') continue
      if (!paramKeys.has(k)) paramKeys.set(k, [])
      if (!paramKeys.get(k).includes(id)) paramKeys.get(k).push(id)
    }
  }
}
const missing = []
for (const [k, ids] of paramKeys) {
  if (!new RegExp(`\\b${k}\\b`).test(driver)) missing.push({ key: k, cases: ids.length, sample: ids.slice(0, 3) })
}
console.log('spec action 参数键总数:', paramKeys.size)
console.log('驱动未覆盖键:', missing.length)
for (const m of missing) console.log(`  ${m.key} (${m.cases} 例: ${m.sample.join(',')})`)
