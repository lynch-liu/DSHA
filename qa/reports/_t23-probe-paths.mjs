// _t23-probe-paths.mjs — t23 路径探针（无管道，Windows 安全）
import { execFileSync } from 'node:child_process'
const a = (args) => { try { return execFileSync('adb', ['-s', 'emulator-5554', ...args], { encoding: 'utf8', timeout: 30000 }).trim() } catch (e) { return 'ERR:' + String(e.stderr || e.stdout || '').trim().slice(0, 100) } }
console.log('engine.zip:', a(['shell', 'run-as', 'com.dsh.shell', 'find', 'files', '-maxdepth', '4', '-name', '*.zip']))
console.log('shizuku:', a(['shell', 'run-as', 'com.dsh.shell', 'find', 'files', '-maxdepth', '2', '-iname', '*shizuku*']))
console.log('order:', a(['shell', 'run-as', 'com.dsh.shell', 'grep', '-n', 'order', 'files/engine-811013fbaa84ad08/files/bundles/dsh-mobile/cordis.patch.yml']))
console.log('window:', a(['shell', 'dumpsys', 'window']))
console.log('native:', a(['shell', 'run-as', 'com.dsh.shell', 'ls', 'files/engine-811013fbaa84ad08/native']))
console.log('engfiles:', a(['shell', 'run-as', 'com.dsh.shell', 'ls', 'files/engine-811013fbaa84ad08/files']))
