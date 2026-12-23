/*
 * EMU-1 / S-2 emulator probe (runs INSIDE node, via arm64run on the emulator).
 * Push to /data/local/tmp and run:  adb shell /data/local/tmp/arm64run /data/local/tmp/emu_engine_probe.js
 * Checks what S-2's exit criteria need, minus the real dsh engine:
 *   platform identity, fs, net (loopback listen on port 0 + self request), crypto, timing.
 * Exits non-zero on any failure so the result is machine-checkable.
 */
const http = require('http');
const crypto = require('crypto');
const fs = require('fs');
const os = require('os');

function fail(msg) { console.error('FAIL: ' + msg); process.exit(1); }

console.log('node      =', process.versions.node);
console.log('arch      =', process.arch, '| platform =', process.platform);
console.log('v8        =', process.versions.v8, '| uv =', process.versions.uv, '| openssl =', process.versions.openssl);
console.log('cpus      =', os.cpus().length, '| freemem MB =', Math.round(os.freemem() / 1048576));
console.log('hostname  =', os.hostname(), '| tmpdir =', os.tmpdir());

// fs round-trip
const p = '/data/local/tmp/emu-probe-fs.txt';
fs.writeFileSync(p, 'ok-' + Date.now());
if (!fs.readFileSync(p, 'utf8').startsWith('ok-')) fail('fs round-trip');
console.log('fs        = OK');

// loopback HTTP: bind port 0 (engine requires this), self request
const server = http.createServer((req, res) => {
  res.writeHead(200, { 'content-type': 'text/plain' });
  res.end('hello-from-translated-node');
});
server.listen(0, '127.0.0.1', () => {
  const port = server.address().port;
  if (!port || server.address().address !== '127.0.0.1') fail('bind 127.0.0.1:0');
  console.log('listen    = OK 127.0.0.1:' + port);
  http.get({ host: '127.0.0.1', port, path: '/' }, (r) => {
    let body = '';
    r.on('data', (c) => (body += c));
    r.on('end', () => {
      if (r.statusCode !== 200 || body !== 'hello-from-translated-node') fail('http round-trip');
      console.log('http      = OK 200 ' + body);
      server.close();

      // crypto + a timing probe so the translation-layer cost is on record
      const t0 = Date.now();
      let h = '';
      for (let i = 0; i < 20000; i++) h = crypto.createHash('sha256').update(h + i).digest('hex');
      const ms = Date.now() - t0;
      console.log('crypto    = OK sha256x20000 in ' + ms + 'ms  tail=' + h.slice(0, 12));

      const t1 = Date.now();
      let n = 0;
      for (let i = 0; i < 20000000; i++) n += i % 7;
      console.log('jitloop   = ' + (Date.now() - t1) + 'ms (n=' + n + ')');
      console.log('ALL PASS');
      process.exit(0);
    });
  }).on('error', (e) => fail('http request: ' + e.message));
});
