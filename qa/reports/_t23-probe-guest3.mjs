// t23：probe guest unlock retry (shade closed)
import { execFileSync } from 'node:child_process'
const adb = (args) => { try { return execFileSync('adb', args, { encoding: 'utf8' }) } catch (e) { return (e.stdout || '') + (e.stderr || '') } }
const S = 'emulator-5554'
adb(['-s', S, 'shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'dshdroid://', '-p', 'com.dsh.shell'])
await new Promise((r) => setTimeout(r, 3500))
let d = adb(['-s', S, 'shell', 'uiautomator', 'dump', '/data/local/tmp/qa-ui.xml && cat /data/local/tmp/qa-ui.xml'])
const nodes = [...d.matchAll(/<node\b([^>]*)\/?>/g)].map((m) => { const a = {}; for (const kv of m[1].matchAll(/([\w-]+)="([^"]*)"/g)) a[kv[1]] = kv[2]; return a })
const clickable = nodes.filter((n) => n.clickable === 'true' && !/systemui|statusbar|notification/i.test(n['resource-id'] || n.class || ''))
console.log('clickable:', clickable.map((n) => `${n['resource-id'] || n.class}|${n.text || ''}`).join(' ; ').slice(0, 500))
const unlock = clickable.find((n) => /Unlock|解锁/i.test(n.text || ''))
if (unlock) {
  const b = unlock['bounds']
  const m = b.match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/)
  const x = (Number(m[1]) + Number(m[3])) / 2, y = (Number(m[2]) + Number(m[4])) / 2
  adb(['-s', S, 'shell', 'input', 'tap', String(x), String(y)])
  await new Promise((r) => setTimeout(r, 3000))
  d = adb(['-s', S, 'shell', 'uiautomator', 'dump', '/data/local/tmp/qa-ui.xml && cat /data/local/tmp/qa-ui.xml'])
  const texts = [...d.matchAll(/text="([^"]+)"/g)].map((x) => x[1]).filter(Boolean)
  console.log('after unlock texts:', texts.slice(0, 20).join(' | '))
} else {
  const texts = [...d.matchAll(/text="([^"]+)"/g)].map((x) => x[1]).filter(Boolean)
  console.log('texts:', texts.slice(0, 15).join(' | '))
}
