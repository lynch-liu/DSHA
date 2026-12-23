'use strict';

// Diagnostic only: packages are staged under out/r4-runner/probes/node_modules.
// 1. node-pty is the untouched upstream package (its loader only looks in
//    prebuilds/<process.platform>-<process.arch>).
// 2. node-pty-android64-alias is an experiment copy that puts the real
//    linux-arm64 prebuilt at prebuilds/android-arm64 so dlopen is attempted.
const path = require('node:path');
const probes = path.resolve(__dirname, '../../probes/node_modules');

function attempt(p) {
  try {
    const mod = require(p);
    return { loaded: true, exportKeys: Object.keys(mod).slice(0, 24) };
  } catch (err) {
    return {
      loaded: false,
      name: err && err.name,
      code: err && err.code,
      message: err && err.message,
    };
  }
}

const stock = attempt(path.join(probes, 'node-pty'));
const android64Alias = attempt(path.join(probes, 'node-pty-android64-alias'));

// node-pty's loader keeps only the last error from its candidate list. The
// alias's second candidate is a nonexistent ./prebuilds path and overwrites the
// real dlopen failure, so ask the ELF loader directly as well.
let directLinuxArm64Elf;
try {
  const nativeModule = { exports: {} };
  process.dlopen(nativeModule, path.join(probes, 'node-pty', 'prebuilds', 'linux-arm64', 'pty.node'));
  directLinuxArm64Elf = { loaded: true, exportKeys: Object.keys(nativeModule.exports) };
} catch (err) {
  directLinuxArm64Elf = {
    loaded: false,
    name: err && err.name,
    code: err && err.code,
    message: err && err.message,
  };
}

console.log('NODE_PTY_PROBE ' + JSON.stringify({
  runtime: { platform: process.platform, arch: process.arch },
  stockRequire: stock,
  linuxArm64ElfUnderAndroidDir: android64Alias,
  directDlopenLinuxArm64: directLinuxArm64Elf,
  note: 'second attempt is an experiment-only directory alias; upstream prebuild is linux-arm64/pty.node',
}, null, 2));
process.exitCode = (stock.loaded || android64Alias.loaded || directLinuxArm64Elf.loaded) ? 0 : 1;
