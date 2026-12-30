// Digest all specs: id/layer/title + per-step type/name/params/expect → reports/_specs-digest.txt
import fs from 'node:fs'
import path from 'node:path'
import { parseYaml } from './src/yaml.mjs'

const out = []
for (const d of ['auto', 'cap', 'compat', 'diag', 'eng', 'entry', 'perm', 'shk', 'ui', 'upg']) {
  const dir = 'specs/' + d
  if (!fs.existsSync(dir)) continue
  for (const f of fs.readdirSync(dir)) {
    if (!f.endsWith('.yml')) continue
    const doc = parseYaml(fs.readFileSync(path.join(dir, f), 'utf8'))
    const id = doc.id || f
    out.push(`== ${id} (${doc.layer}/${doc.surface}) ${doc.title || ''}`)
    for (const s of doc.steps || []) {
      out.push(`  ${s.id} [${s.type || '?'}] ${s.name || ''} params=${JSON.stringify(s.params || {})} expect=${JSON.stringify(s.expect || {})}`)
    }
  }
}
fs.writeFileSync('reports/_specs-digest.txt', out.join('\n'), 'utf8')
console.log('cases', out.filter((l) => l.startsWith('==')).length)
