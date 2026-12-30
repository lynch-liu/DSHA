// 一次性侦察：run-as 文件树 + dumpsys 关键面（供驱动实现参考，不入库）
import { spawnSync } from 'node:child_process'
const S = 'emulator-5554'
const adb = (args, timeoutMs = 30000) => {
  const r = spawnSync('adb', ['-s', S, ...args], { encoding: 'utf8', timeout: timeoutMs, maxBuffer: 32 * 1024 * 1024 })
  return { code: r.status, out: (r.stdout || '').trim(), err: (r.stderr || '').trim() }
}
console.log('== run-as ls files')
console.log(adb(['shell', 'run-as', 'com.dsh.shell', 'ls', '-l', 'files']).out.slice(0, 2000))
console.log('== run-as ls files/engine-current')
console.log(adb(['shell', 'run-as', 'com.dsh.shell', 'cat', 'files/engine-current']).out)
console.log('== run-as find db files')
console.log(adb(['shell', 'run-as', 'com.dsh.shell', 'find', 'files', '-name', '*.db', '-o', '-name', '*.json', '-o', '-name', '*.jsonl'], 60000).out.slice(0, 3000))
console.log('== dumpsys notification listener')
console.log(adb(['shell', 'dumpsys', 'notification']).out.split('\n').filter((l) => /com\.dsh|Listener|listener/i.test(l)).slice(0, 20).join('\n'))
console.log('== dumpsys package services')
console.log(adb(['shell', 'dumpsys', 'package', 'com.dsh.shell']).out.split('\n').filter((l) => /Service|permission=|notification/i.test(l)).slice(0, 30).join('\n'))
console.log('== logcat DSH tags')
console.log(adb(['shell', 'logcat', '-d', '-t', '3000']).out.split('\n').filter((l) => /DSH|dsh|entryUrl|engine/i.test(l)).slice(-25).join('\n'))
console.log('== appops notification')
console.log(adb(['shell', 'appops', 'get', 'com.dsh.shell']).out.slice(0, 800))
