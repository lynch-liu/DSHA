// t23：probe explicit activity starts
import { execFileSync } from 'node:child_process'
const adb = (args) => { try { return execFileSync('adb', args, { encoding: 'utf8' }) } catch (e) { return `ERR: ${(e.stdout || '')}${(e.stderr || '')}` } }
const S = 'emulator-5554'
for (const act of ['com.dsh.shell/.PermissionActivity', 'com.dsh.shell/.SettingsActivity', 'com.dsh.shell/.AutomationActivity']) {
  const r = adb(['-s', S, 'shell', 'am', 'start', '-n', act])
  await new Promise((res) => setTimeout(res, 2500))
  const d = adb(['-s', S, 'shell', 'dumpsys', 'activity', 'activities'])
  const m = d.match(/ResumedActivity[:=][^A]*ActivityRecord\{[^}]*?\s+([a-zA-Z0-9._]+\/[a-zA-Z0-9._]+)/)
  console.log(act, '→', m ? m[1] : '(no resumed)', '| am out:', String(r).split('\n')[0].slice(0, 80))
}
