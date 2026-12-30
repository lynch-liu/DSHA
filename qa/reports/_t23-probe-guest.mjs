// t23：probe guest mode screen → tap unlock → index sections
import { execFileSync } from 'node:child_process'
const adb = (args) => { try { return execFileSync('adb', args, { encoding: 'utf8' }) } catch (e) { return (e.stdout || '') + (e.stderr || '') } }
const S = 'emulator-5554'
const dump = () => adb(['-s', S, 'shell', 'uiautomator', 'dump', '/data/local/tmp/qa-ui.xml && cat /data/local/tmp/qa-ui.xml'])
let d = dump()
const nodes = [...d.matchAll(/<node\b([^>]*)\/?>/g)].map((m) => { const a = {}; for (const kv of m[1].matchAll(/([\w-]+)="([^"]*)"/g)) a[kv[1]] = kv[2]; return a })
const clickable = nodes.filter((n) => n.clickable === 'true')
console.log('clickable nodes:', clickable.map((n) => `${n['resource-id'] || n.class}|${n.text || ''}`).join(' ; ').slice(0, 500))
// tap the unlock button (text contains Unlock)
const unlock = clickable.find((n) => /Unlock/i.test(n.text || ''))
if (unlock) {
  const b = unlock['bounds'] // [x1,y1][x2,y2]
  const m = b.match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/)
  const x = (Number(m[1]) + Number(m[3])) / 2, y = (Number(m[2]) + Number(m[4])) / 2
  adb(['-s', S, 'shell', 'input', 'tap', String(x), String(y)])
  await new Promise((r) => setTimeout(r, 3000))
  d = dump()
  const texts = [...d.matchAll(/text="([^"]+)"/g)].map((x2) => x2[1]).filter(Boolean)
  console.log('after unlock texts:', texts.slice(0, 20).join(' | '))
} else {
  console.log('no unlock button found')
}
