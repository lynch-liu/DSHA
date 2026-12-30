// t23：诊断 CDP 页面选择——列出所有 webview socket 与页面
import { execFileSync } from 'node:child_process'
const serial = 'emulator-5554'
const adb = (args) => execFileSync('adb', ['-s', serial, ...args], { encoding: 'utf8', timeout: 30000 })
console.log('pids:', adb(['shell', 'pidof', 'com.dsh.shell']).trim())
const unix = adb(['shell', 'cat', '/proc/net/unix']).match(/webview_devtools_remote[^\n]*/g) || []
console.log('sockets:', unix.join(' ; ').slice(0, 300))
for (const l of adb(['forward', '--list']).split('\n')) if (l.trim()) console.log('fwd:', l)
