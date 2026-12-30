// 侦察3：node-pty 包、native 目录、cordis.patch.yml 全文、plugin locale 文件名
import { spawnSync } from 'node:child_process'
const S = 'emulator-5554'
const adb = (args, timeoutMs = 60000) => {
  const r = spawnSync('adb', ['-s', S, 'shell', ...args], { encoding: 'utf8', timeout: timeoutMs, maxBuffer: 64 * 1024 * 1024 })
  return { code: r.status, out: (r.stdout || '').trim(), err: (r.stderr || '').trim() }
}
console.log('== node_modules pty')
console.log(adb(['run-as', 'com.dsh.shell', 'ls', 'files/engine-811013fbaa84ad08/node_modules'], 90000).out.split('\n').filter(l => /pty|terminal/i.test(l)).join('\n'))
console.log('== native dir')
console.log(adb(['run-as', 'com.dsh.shell', 'ls', '-R', 'files/engine-811013fbaa84ad08/native'], 90000).out.slice(0, 1200))
console.log('== cordis.patch.yml')
console.log(adb(['run-as', 'com.dsh.shell', 'cat', 'files/dsh-home/profiles/dsh-mobile/cordis.patch.yml']).out.slice(0, 2500))
console.log('== plugin locale files')
console.log(adb(['run-as', 'com.dsh.shell', 'ls', 'files/engine-811013fbaa84ad08/files/dsh-home/profiles/dsh-mobile/node_modules/@dsh-android/plugin-android-settings/locale']).out)
console.log('== prebuilts')
console.log(adb(['run-as', 'com.dsh.shell', 'ls', '-R', 'files/engine-811013fbaa84ad08/prebuilts'], 90000).out.slice(0, 800))
console.log('== checks dir')
console.log(adb(['run-as', 'com.dsh.shell', 'ls', 'files/engine-811013fbaa84ad08/checks']).out)
