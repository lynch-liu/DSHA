// t23：L3/L4 模拟器批量复跑（42 例）
import { execFileSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'

const root = 'C:/LOCAL/DSHA/repo/qa'
const outRoot = path.join(root, 'reports/t23-emulator-L3L4')
fs.mkdirSync(outRoot, { recursive: true })

const SUBDIR = { auto: 'auto', cap: 'cap', compat: 'compat', diag: 'diag', eng: 'eng', entry: 'entry', perm: 'perm', shk: 'shk', ui: 'ui', upg: 'upg' }

const ids = fs.readdirSync(path.join(root, 'reports/t19-emulator-L3L4')).filter((d) => {
  return fs.existsSync(path.join(root, 'reports/t19-emulator-L3L4', d, 'result.json'))
})

const summary = []
for (const id of ids) {
  const sub = SUBDIR[id.split('-')[0]] || id.split('-')[0]
  const spec = path.join(root, 'specs', sub, id + '.yml')
  if (!fs.existsSync(spec)) { summary.push({ id, error: 'spec missing', spec }); continue }
  const out = path.join(outRoot, id)
  fs.mkdirSync(out, { recursive: true })
  const t0 = Date.now()
  let code = 0, tail = ''
  try {
    const outBuf = execFileSync('node', [path.join(root, 'engine/bin/qa.mjs'), 'run', '--spec', spec, '--device', 'emulator', '--serial', 'emulator-5554', '--out', out], { cwd: root, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], timeout: 300000 })
    tail = String(outBuf).split('\n').slice(-3).join(' | ')
  } catch (e) {
    code = e.status ?? 1
    tail = String(e.stdout || '').split('\n').slice(-2).join(' | ') + ' || ' + String(e.stderr || '').split('\n').slice(-2).join(' | ')
  }
  let r = null
  try { r = JSON.parse(fs.readFileSync(path.join(out, 'result.json'), 'utf8')) } catch { /* ignore */ }
  const c = r?.cases?.[0]
  summary.push({ id, exit: code, ms: Date.now() - t0, failed: c ? c.steps.filter((s) => s.status === 'failed').length : null, steps: c ? c.steps.length : null, complete: c?.complete, tail: tail.slice(0, 220) })
  console.log(`[${summary.length}/${ids.length}] ${id} exit=${code} failed=${summary[summary.length - 1].failed} ${summary[summary.length - 1].tail}`)
}
fs.writeFileSync(path.join(outRoot, '_summary.json'), JSON.stringify(summary, null, 2))
const green = summary.filter((s) => s.failed === 0)
console.log(`DONE total=${summary.length} green=${green.length} red=${summary.length - green.length}`)
for (const s of summary) if (s.failed) console.log(`RED ${s.failed}/${s.steps} ${s.id}`)
