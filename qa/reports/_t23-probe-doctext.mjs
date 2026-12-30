// t23：只读取证——设置页当前文本面（诊断入口关键词是否在页面）
import { execFileSync } from 'node:child_process'
const serial = 'emulator-5554'
const adb = (args) => execFileSync('adb', ['-s', serial, ...args], { encoding: 'utf8', timeout: 60000 })
const pkg = 'com.dsh.shell'
console.log('activity:', (adb(['shell', 'dumpsys', 'activity', 'activities']).match(/ResumedActivity[: ]*ActivityRecord\{[^}]*com\.dsh\.shell[^}]*\}/)?.[0] || '(empty)').slice(0, 120))
const dump = adb(['shell', 'uiautomator', 'dump', '/dev/tty'])
const texts = [...dump.matchAll(/text="([^"]+)"/g)].map((m) => m[1]).filter(Boolean)
console.log('uiautomator texts:', texts.length)
console.log(texts.slice(0, 40).join(' | '))
