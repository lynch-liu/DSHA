// t23：close shade → dump app → tap unlock → verify index
import { execFileSync } from 'node:child_process'
const adb = (args) => { try { return execFileSync('adb', args, { encoding: 'utf8' }) } catch (e) { return (e.stdout || '') + (e.stderr || '') } }
const S = 'emulator-5554'
adb(['-s', S, 'shell', 'input', 'keyevent', 'KEYCODE_BACK'])
await new Promise((r) => setTimeout(r, 800))
adb(['-s', S, 'shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'dshdroid://', '-p', 'com.dsh.shell'])
await new Promise((r) => setTimeout(r, 3500))
let d = adb(['-s', S, 'shell', 'uiautomator', 'dump', '/data/local/tmp/qa-ui.xml && cat /data/local/tmp/qa-ui.xml'])
const nodes = [...d.matchAll(/<node\b([^>]*)\/?>/g)].map((m) => { const a = {}; for (const kv of m[1].matchAll(/([\w-]+)="([^"]*)"/g)) a[kv[1]] = kv[2]; return a })
const clickable = nodes.filter((n) => n.clickable === 'true' && !/systemui|statusbar|notification|shade|expand/i.test((n['resource-id'] || '') + (n.class || '')))
console.log('clickable:', clickable.map((n) => `${n['resource-id'] || n.class}|${n.text || ''}`).join(' ; ').slice(0, 400))
const unlock = clickable.find((n) => /Unlock|解锁/i.test(n.text || ''))
if (unlock) {
  const m = unlock['bounds'].match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/)
  adb(['-s', S, 'shell', 'input', 'tap', String((Number(m[1]) + Number(m[3])) / 2), String((Number(m[2]) + Number(m[4])) / 2)])
  await new Promise((r) => setTimeout(r, 3000))
  d = adb(['-s', S, 'shell', 'uiautomator', 'dump', '/data/local/tmp/qa-ui.xml && cat /data/local/tmp/qa-ui.xml'])
  const texts = [...d.matchAll(/text="([^"]+)"/g)].map((x) => x[1]).filter(Boolean)
  console.log('AFTER UNLOCK texts:', texts.slice(0, 20).join(' | '))
  const dd = adb(['-s', S, 'shell', 'dumpsys', 'activity', 'activities'])
  const act = dd.match(/ResumedActivity[:=][^A]*ActivityRecord\{[^}]*?\s+([a-zA-Z0-9._]+\/[a-zA-Z0-9._]+)/)
  console.log('activity:', act ? act[1] : '(none)')
} else {
  console.log('no unlock btn; texts:', [...d.matchAll(/text="([^"]+)"/g)].map((x) => x[1]).filter(Boolean).slice(0, 10).join(' | '))
}
