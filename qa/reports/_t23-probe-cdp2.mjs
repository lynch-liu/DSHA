// _t23-probe-cdp2.mjs — CDP /json 与 activity 解析探针
import { execFileSync } from 'node:child_process'
const a = (args) => { try { return execFileSync('adb', ['-s', 'emulator-5554', ...args], { encoding: 'utf8', timeout: 30000 }).trim() } catch (e) { return 'ERR:' + String(e.stderr || e.stdout || '').trim().slice(0, 120) } }
const pid = a(['shell', 'pidof', 'com.dsh.shell'])
console.log('pid:', pid)
const fwd = a(['forward', 'tcp:9223', `localabstract:webview_devtools_remote_${pid.split(/\s+/)[0]}`])
console.log('fwd:', fwd)
try {
  const res = await fetch('http://127.0.0.1:9223/json', { signal: AbortSignal.timeout(8000) })
  const pages = await res.json()
  console.log('pages:', JSON.stringify(pages).slice(0, 400))
} catch (e) { console.log('fetch err:', e.message) }
const act = a(['shell', 'dumpsys', 'activity', 'activities'])
const m = act.match(/(?:mResumedActivity|topResumedActivity|ResumedActivity):\s*(.+)/)
console.log('activity match:', m ? m[1] : '(none)', '| raw has ResumedActivity:', act.includes('ResumedActivity'))
