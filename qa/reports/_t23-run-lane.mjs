// t23：批量跑指定 device 车道（id→spec 路径自动映射，SUBDIR bug 修复版）
import { execFileSync } from 'node:child_process'
import fs from 'node:fs'
import path from 'node:path'

const root = 'C:/LOCAL/DSHA/repo/qa'
const device = process.argv[2] || 'emulator'
const serial = process.argv[3] || (device === 'emulator' ? 'emulator-5554' : '')
const outRoot = path.join(root, `reports/t23-${device}-batch`)
fs.rmSync(outRoot, { recursive: true, force: true })
fs.mkdirSync(outRoot, { recursive: true })

// id → spec 路径全量映射
const specOf = new Map()
for (const dir of fs.readdirSync(path.join(root, 'specs'))) {
  const dp = path.join(root, 'specs', dir)
  if (!fs.statSync(dp).isDirectory()) continue
  for (const f of fs.readdirSync(dp)) if (f.endsWith('.yml')) specOf.set(path.basename(f, '.yml'), path.join(dp, f))
}

// device 车道过滤：读 spec device 字段（兼容单行 [a, b] 与多行 - a / - b 两种写法）
const lane = []
for (const [id, spec] of specOf) {
  const txt = fs.readFileSync(spec, 'utf8')
  const single = txt.match(/^device:\s*\[([^\]]*)\]/m)
  const multi = txt.match(/^device:\s*\n((?:\s+-\s+(\S+)\s*\n?)+)/m)
  const devs = single ? single[1].split(',').map((s) => s.trim().replace(/^["']|["']$/g, '')).filter(Boolean)
    : multi ? multi[1].split('\n').map((l) => l.trim().replace(/^-\s*/, '')).filter(Boolean) : []
  const want = device === 'host-engine' ? 'host-engine' : device
  if (devs.includes(want)) lane.push({ id, spec })
}
lane.sort((a, b) => a.id.localeCompare(b.id))

const summary = []
for (const { id, spec } of lane) {
  const out = path.join(outRoot, id)
  fs.mkdirSync(out, { recursive: true })
  const t0 = Date.now()
  let code = 0, tail = ''
  try {
    const outBuf = execFileSync('node', [path.join(root, 'engine/bin/qa.mjs'), 'run', '--spec', spec, '--device', device, '--out', out, ...(serial ? ['--serial', serial] : [])], { cwd: root, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'], timeout: 420000 })
    tail = String(outBuf).split('\n').slice(-2).join(' | ')
  } catch (e) {
    code = e.status ?? 1
    tail = String(e.stdout || '').split('\n').slice(-2).join(' | ') + ' || ' + String(e.stderr || '').split('\n').slice(-2).join(' | ')
  }
  let r = null
  try { r = JSON.parse(fs.readFileSync(path.join(out, 'result.json'), 'utf8')) } catch { /* ignore */ }
  const c = r?.cases?.[0]
  const failed = c ? c.steps.filter((s) => s.status === 'failed').length : null
  summary.push({ id, exit: code, ms: Date.now() - t0, failed, steps: c ? c.steps.length : null, complete: c?.complete })
  console.log(`[${summary.length}/${lane.length}] ${id} exit=${code} failed=${failed}`)
}
fs.writeFileSync(path.join(outRoot, '_summary.json'), JSON.stringify(summary, null, 2))
const green = summary.filter((s) => s.failed === 0)
console.log(`DONE total=${summary.length} green=${green.length} red=${summary.length - green.length} skip=${summary.filter((s) => s.failed == null).length}`)
for (const s of summary) if (s.failed) console.log(`RED ${s.failed}/${s.steps} ${s.id}`)
