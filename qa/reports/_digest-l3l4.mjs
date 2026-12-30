// t23 侦察4：从 L3/L4 spec 提取全部 action 形状 + assert 键（紧凑摘要）
import fs from 'node:fs'
import path from 'node:path'

const root = 'C:/LOCAL/DSHA/repo/qa/specs'
const cases = []
for (const dir of fs.readdirSync(root)) {
  const dirPath = path.join(root, dir)
  if (!fs.statSync(dirPath).isDirectory()) continue
  for (const f of fs.readdirSync(dirPath)) {
    if (!f.endsWith('.yml')) continue
    const doc = fs.readFileSync(path.join(dirPath, f), 'utf8')
    if (!/^\s*layer:\s*L[34]\s*$/m.test(doc)) continue
    // 简易 YAML 解析（steps 段）
    const lines = doc.split('\n')
    const steps = []
    let inSteps = false
    let cur = null
    for (const line of lines) {
      if (/^steps:\s*$/.test(line)) { inSteps = true; continue }
      if (inSteps && /^\S/.test(line)) break
      if (!inSteps) continue
      const stepMatch = line.match(/^\s*-\s+id:\s*(\S+)/)
      if (stepMatch) { cur = { id: stepMatch[1], type: null, action: null, params: {}, expect: {} }; steps.push(cur); continue }
      if (!cur) continue
      const typeMatch = line.match(/^\s*type:\s*(\S+)/)
      if (typeMatch) { cur.type = typeMatch[1]; continue }
      const actionMatch = line.match(/^\s*action:\s*(.+?)\s*(?:#.*)?$/)
      if (actionMatch && cur.type === 'action') { cur.action = actionMatch[1]; continue }
      if (cur.type === 'action') {
        const pm = line.match(/^\s+(\w+):\s*(.+?)\s*$/)
        if (pm && !/^(id|type|name|params|expect|path|when|desc|note)$/.test(pm[1])) cur.params[pm[1]] = pm[2].replace(/^['"]|['"]$/g, '')
      }
      if (cur.type === 'assert' || cur.type === 'shot') {
        const em = line.match(/^\s+(\w+):\s*(.+?)\s*$/)
        if (em && !/^(id|type|name|path|when|desc|note|params|expect)/.test(em[1])) {
          cur.expect[em[1]] = em[2].replace(/^['"]|['"]$/g, '')
        }
      }
    }
    const idMatch = doc.match(/^id:\s*(\S+)/m)
    cases.push({ id: idMatch[1], file: dir + '/' + f, steps })
  }
}
cases.sort((a, b) => a.id.localeCompare(b.id))
const actions = {}
const keys = {}
for (const c of cases) {
  for (const s of c.steps) {
    if (s.type === 'action' && s.params) {
      const shape = Object.keys(s.params).join('+')
      if (!actions[shape]) actions[shape] = []
      actions[shape].push({ id: c.id, step: s.id, params: s.params })
    }
    if (s.type === 'assert') for (const k of Object.keys(s.expect)) {
      if (!keys[k]) keys[k] = []
      keys[k].push({ id: c.id, step: s.id, expect: s.expect[k] })
    }
  }
}
console.log('CASES', cases.length)
console.log('\n== ACTION SHAPES (' + Object.keys(actions).length + ')')
for (const [a, uses] of Object.entries(actions)) {
  const paramSets = uses.map(u => JSON.stringify(u.params))
  const uniq = [...new Set(paramSets)]
  console.log(`\n${a}  [${uses.length} uses]`)
  for (const u of uses.slice(0, 3)) console.log(`   ${u.id} ${u.step} ${JSON.stringify(u.params)}`)
  if (uniq.length > 3) console.log(`   ... +${uses.length - 3} more`)
}
console.log('\n== ASSERT KEYS (' + Object.keys(keys).length + ')')
for (const [k, uses] of Object.entries(keys)) {
  const expects = [...new Set(uses.map(u => String(u.expect)))]
  console.log(`${k}  [${uses.length}] expects=${JSON.stringify(expects.slice(0, 4))}${expects.length > 4 ? ' ...' : ''}`)
}
fs.writeFileSync('C:/LOCAL/DSHA/repo/qa/reports/_t23-digest.json', JSON.stringify({ cases, actions, keys }, null, 1), 'utf8')
console.log('\nDIGEST → reports/_t23-digest.json')
