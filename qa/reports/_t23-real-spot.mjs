// t23：真机抽验 real-only 4 例（spot-only，避开全量车道）
import { execFileSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'

const root = 'C:/LOCAL/DSHA/repo/qa'
const ids = ['autoagent-001', 'autocharge-001', 'shkadb-001', 'upgcompat-001']
// id → spec 路径映射（与 lane 脚本同口径）
const specOf = new Map()
for (const dir of fs.readdirSync(path.join(root, 'specs'))) {
  const dp = path.join(root, 'specs', dir)
  if (!fs.statSync(dp).isDirectory()) continue
  for (const f of fs.readdirSync(dp)) if (f.endsWith('.yml')) specOf.set(path.basename(f, '.yml'), path.join(dp, f))
}
const outRoot = path.join(root, 'reports/t23-real-spot-final')
fs.rmSync(outRoot, { recursive: true, force: true })
fs.mkdirSync(outRoot, { recursive: true })
const serial = process.argv[2] || ''
for (const id of ids) {
  const spec = specOf.get(id)
  const out = path.join(outRoot, id)
  fs.mkdirSync(out, { recursive: true })
  const t0 = Date.now()
  let code = 0, tail = ''
  try {
    const outBuf = execFileSync('node', [path.join(root, 'engine/bin/qa.mjs'), 'run', '--spec', spec, '--device', 'real', '--out', out, ...(serial ? ['--serial', serial] : [])], { cwd: root, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], timeout: 420000 })
    tail = String(outBuf).split('\n').slice(-2).join(' | ')
  } catch (e) {
    code = e.status ?? 1
    tail = String(e.stdout || '').split('\n').slice(-3).join(' | ')
  }
  let r = null
  try { r = JSON.parse(fs.readFileSync(path.join(out, 'result.json'), 'utf8')) } catch { /* ignore */ }
  const c = r?.cases?.[0]
  const failed = c ? c.steps.filter((s) => s.status === 'failed').length : null
  const skipped = c ? c.steps.filter((s) => s.status === 'skipped').length : null
  console.log(`${id} exit=${code} failed=${failed} skipped=${skipped} (${((Date.now() - t0) / 1000).toFixed(0)}s)`)
}
