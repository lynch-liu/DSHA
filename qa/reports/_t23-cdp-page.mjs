// t23：抓取当前 CDP 页面 url 与正文（判断页面是否设置页）
import { execFileSync } from 'node:child_process'
const serial = 'emulator-5554'
const adb = (args) => execFileSync('adb', ['-s', serial, ...args], { encoding: 'utf8', timeout: 30000 })
const pages = JSON.parse(execFileSync('curl.exe', ['-s', 'http://127.0.0.1:9222/json'], { encoding: 'utf8', timeout: 15000 }))
for (const p of pages) console.log('page:', p.type, p.url.slice(0, 90))
const page = pages.find((p) => p.type === 'page' && /^https?:\/\//.test(p.url || ''))
if (!page) { console.log('NO REAL PAGE'); process.exit(0) }
// 复用驱动的 CDP 类太重，直接用 curl 拿不了 WS；改用 dumpsys 文本面 + activity
console.log('activity:', (adb(['shell', 'dumpsys', 'activity', 'activities']).match(/ResumedActivity[^\n]*/)?.[0] || '?').slice(0, 110))
const dump = adb(['shell', 'uiautomator', 'dump', '/dev/tty'])
const texts = [...dump.matchAll(/text="([^"]+)"/g)].map((m) => m[1]).filter(Boolean)
console.log('uiautomator texts(' + texts.length + '):', texts.slice(0, 30).join(' | '))
