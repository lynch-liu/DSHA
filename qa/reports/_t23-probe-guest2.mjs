// t23：probe guest mode retry — close shade, dump app
import { execFileSync } from 'node:child_process'
const adb = (args) => { try { return execFileSync('adb', args, { encoding: 'utf8' }) } catch (e) { return (e.stdout || '') + (e.stderr || '') } }
const S = 'emulator-5554'
adb(['-s', S, 'shell', 'input', 'keyevent', 'KEYCODE_BACK'])
adb(['-s', S, 'shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', 'dshdroid://', '-p', 'com.dsh.shell'])
await new Promise((r) => setTimeout(r, 3500))
const d = adb(['-s', S, 'shell', 'uiautomator', 'dump', '/data/local/tmp/qa-ui.xml && cat /data/local/tmp/qa-ui.xml'])
const nodes = [...d.matchAll(/<node\b([^>]*)\/?>/g)].map((m) => { const a = {}; for (const kv of m[1].matchAll(/([\w-]+)="([^"]*)"/g)) a[kv[1]] = kv[2]; return a })
const clickable = nodes.filter((n) => n.clickable === 'true')
console.log('clickable:', clickable.map((n) => `${n['resource-id'] || n.class}|${n.text || ''}`).join(' ; ').slice(0, 600))
const texts = [...d.matchAll(/text="([^"]+)"/g)].map((x) => x[1]).filter(Boolean)
console.log('texts:', texts.slice(0, 25).join(' | '))
