// t23：深链路由探针——warm app + guest unlock 后 dshdroid://permissions 是否唤起 PermissionActivity
import { execFileSync } from 'node:child_process'
const serial = 'emulator-5554'
const adb = (args) => execFileSync('adb', ['-s', serial, ...args], { encoding: 'utf8', timeout: 60000 })
const pkg = 'com.dsh.shell'
const act = () => (adb(['shell', 'dumpsys', 'activity', 'activities']).match(/ResumedActivity[: ]*ActivityRecord\{[^}]*com\.dsh\.shell\/\.\w+/)?.[0] || '(empty)')
console.log('0 pidof:', (adb(['shell', 'pidof', pkg]).out || '').trim() || '(cold)')
if (!(adb(['shell', 'pidof', pkg]).out || '').trim()) {
  adb(['shell', 'monkey', '-p', pkg, '-c', 'android.intent.category.LAUNCHER', '1'])
  for (let i = 0; i < 12; i++) { await new Promise((r) => setTimeout(r, 2500)); if ((adb(['shell', 'pidof', pkg]).out || '').trim()) break }
}
console.log('1 warm activity:', act())
for (const link of ['dshdroid://permissions', 'dshdroid://settings']) {
  adb(['shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-d', link, '-p', pkg])
  for (let i = 0; i < 8; i++) {
    await new Promise((r) => setTimeout(r, 2000))
    const a = act()
    if (a.includes('.PermissionActivity') || a.includes('.SettingsActivity')) { console.log(`${link} → ${a} (iter ${i})`); break }
    console.log(`${link} iter${i}: ${a}`)
  }
}
