// 侦察2：engine 目录结构 + node-pty + locale 表（供 host-engine 驱动实现参考）
import { spawnSync } from 'node:child_process'
const S = 'emulator-5554'
const adb = (args, timeoutMs = 60000) => {
  const r = spawnSync('adb', ['-s', S, 'shell', ...args], { encoding: 'utf8', timeout: timeoutMs, maxBuffer: 64 * 1024 * 1024 })
  return { code: r.status, out: (r.stdout || '').trim(), err: (r.stderr || '').trim() }
}
console.log('== engine dir top')
console.log(adb(['run-as', 'com.dsh.shell', 'ls', '-l', 'files/engine-811013fbaa84ad08']).out.slice(0, 1200))
console.log('== node-pty search')
console.log(adb(['run-as', 'com.dsh.shell', 'find', 'files', '-iname', '*pty*'], 90000).out.slice(0, 1500))
console.log('== locale tables')
console.log(adb(['run-as', 'com.dsh.shell', 'find', 'files/engine-811013fbaa84ad08', '-iname', '*locale*', '-o', '-iname', 'values*'], 90000).out.slice(0, 2000))
console.log('== cordis.patch.yml terminal lines')
console.log(adb(['run-as', 'com.dsh.shell', 'grep', '-n', 'terminal\\|pty', 'files/dsh-home/profiles/dsh-mobile/cordis.patch.yml']).out.slice(0, 800))
