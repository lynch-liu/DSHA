'use strict';
// t30-device native module matrix checks (run under dlopen_runner on device).
// PROBES = staged node_modules root (node-pty/sharp/koffi/sherpa-onnx-node
// extracted from the production engine.zip payload).
const path = require('node:path');
const probes = process.env.PROBES
  ? path.resolve(process.env.PROBES)
  : path.resolve(__dirname, 'probes');

function attempt(label, p) {
  try {
    const mod = require(p);
    return { label, loaded: true, type: typeof mod, keys: Object.keys(mod).slice(0, 16) };
  } catch (err) {
    return {
      label,
      loaded: false,
      name: err && err.name,
      code: err && err.code,
      message: String(err && err.message).slice(0, 300),
    };
  }
}

function directDlopen(label, p) {
  try {
    const nativeModule = { exports: {} };
    process.dlopen(nativeModule, p);
    return { label, loaded: true, keys: Object.keys(nativeModule.exports).slice(0, 16) };
  } catch (err) {
    return {
      label,
      loaded: false,
      name: err && err.name,
      code: err && err.code,
      message: String(err && err.message).slice(0, 300),
    };
  }
}

const out = { probes, checks: [] };
out.checks.push(
  attempt('node-pty (stock, production payload)', path.join(probes, 'node-pty')),
  attempt('sharp (stock, production payload)', path.join(probes, 'sharp')),
  attempt('koffi (FFI, production payload)', path.join(probes, 'koffi')),
  attempt('sherpa-onnx-node (production payload)', path.join(probes, 'sherpa-onnx-node')),
  directDlopen('hello-addon.node (DT_NEEDED libnode)', path.join(__dirname, 'hello-addon.node'))
);
console.log('NATIVE_MATRIX ' + JSON.stringify(out, null, 2));
const anyOk = out.checks.some(c => c.loaded);
process.exitCode = anyOk ? 0 : 1;
