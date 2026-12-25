
const { spawn, execSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const node = process.argv[2];
const stage = process.argv[3];
const verify = process.argv[4];
const homeDir = process.argv[5];
const tag = process.argv[6];
const out = path.join(verify, 'boot-' + tag + '.out');
const err = path.join(verify, 'boot-' + tag + '.err');
const log = path.join(homeDir, 'engine-probe.log');
try { fs.rmSync(log, { force: true }); } catch {}
const child = spawn(node, ['bin/dsh.mjs', '--profile', 'dsh-mobile', '--host', '127.0.0.1', '--port', '0', '--no-open'], {
  cwd: stage,
  env: Object.assign({}, process.env, { DSH_HOME: homeDir }),
  stdio: ['ignore', fs.openSync(out, 'w'), fs.openSync(err, 'w')],
  windowsHide: true,
});
let found = null;
const t0 = Date.now();
const timer = setInterval(() => {
  try {
    const c = fs.readFileSync(log, 'utf8');
    if (c.includes('states=')) { found = c; }
  } catch {}
  if (found || Date.now() - t0 > 120000 || child.exitCode !== null) {
    clearInterval(timer);
    try { execSync('taskkill /PID ' + child.pid + ' /T /F', { stdio: 'ignore' }); } catch {}
    if (found) {
      fs.copyFileSync(log, path.join(verify, 'engine-probe-' + tag + '.log'));
      const m = found.match(/states=\{[^}]*\}/g);
      console.log('BOOT-' + tag + ' OK states=' + (m ? m[m.length - 1] : '?'));
    } else {
      const e = fs.readFileSync(err, 'utf8').split('\n').slice(-4).join(' | ');
      console.log('BOOT-' + tag + ' FAIL exit=' + child.exitCode + ' errTail=' + e);
    }
    process.exit(0);
  }
}, 2000);
