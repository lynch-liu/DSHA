'use strict';
// hello-addon.node smoke on device: dlopen the NDK-built addon (DT_NEEDED
// libnode/liblogshim/libc++_shared) and call its N-API export.
const path = require('node:path');
const addonPath = path.join(__dirname, 'hello-addon.node');
const checks = [];
try {
  const nativeModule = { exports: {} };
  process.dlopen(nativeModule, addonPath);
  checks.push({ dlopen: true, keys: Object.keys(nativeModule.exports) });
  const addon = nativeModule.exports;
  if (typeof addon.hello === 'function') {
    const r = addon.hello('android-arm64-real');
    checks.push({ call: 'hello', ok: typeof r === 'string' && r.length > 0, got: r });
  } else {
    checks.push({ call: 'hello', ok: false, reason: 'no hello export' });
  }
} catch (err) {
  checks.push({
    dlopen: false,
    name: err && err.name,
    code: err && err.code,
    message: String(err && err.message).slice(0, 400),
  });
}
console.log('ADDLON_SMOKE ' + JSON.stringify({ arch: process.arch, checks }, null, 2));
process.exitCode = checks.every(c => c.dlopen !== false && c.ok !== false) ? 0 : 1;
