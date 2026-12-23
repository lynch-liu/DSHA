'use strict';
// Direct dlopen probes for published prebuilds (staged beside libnode):
//  - node-pty android-arm64 alias (= published linux-arm64 prebuild renamed)
// Documents the exact dlerror on bionic (expected: glibc deps missing).
const path = require('node:path');
const probes = [
  ['node-pty alias prebuild (published linux-arm64 renamed)', path.join(__dirname, 'probes', 'node-pty-alias', 'prebuilds', 'android-arm64', 'pty.node')],
];
for (const [label, p] of probes) {
  try {
    const m = { exports: {} };
    process.dlopen(m, p);
    console.log('DLOPEN ' + label + ' OK keys=' + JSON.stringify(Object.keys(m.exports)));
  } catch (err) {
    console.log('DLOPEN ' + label + ' FAIL code=' + (err && err.code) + ' name=' + (err && err.name) + ' msg=' + String(err && err.message).slice(0, 400));
  }
}
