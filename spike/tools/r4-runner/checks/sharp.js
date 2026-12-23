'use strict';

// Diagnostic only: staged under out/r4-runner/probes/node_modules.
// The host pnpm install materialized only Windows sharp binaries. For an
// authentic Linux-on-ARM probe, scratch also contains the exact optional
// package versions declared by sharp 0.35.5, fetched from registry.npmjs.org:
//   @img/sharp-linux-arm64@0.35.5 and @img/sharp-libvips-linux-arm64@1.3.4.
// First: require untouched sharp/JS. Second: load the official linux-arm64
// package's `index.cjs` entrypoint, which requires its bundled .node binary.
// The package root and absolute `sharp.node` are not exported (package exports
// only map the bare specifier `@img/sharp-linux-arm64/sharp.node`), so those
// forms would only report MODULE_NOT_FOUND before reaching the native loader.
const path = require('node:path');
const probes = path.resolve(__dirname, '../../probes/node_modules');

function attempt(p) {
  try {
    const mod = require(p);
    return { loaded: true, type: typeof mod };
  } catch (err) {
    return {
      loaded: false,
      name: err && err.name,
      code: err && err.code,
      message: err && err.message,
    };
  }
}

const stock = attempt(path.join(probes, 'sharp'));
const officialLinuxArm64 = attempt(path.join(probes, '@img', 'sharp-linux-arm64', 'index.cjs'));
console.log('SHARP_PROBE ' + JSON.stringify({
  runtime: { platform: process.platform, arch: process.arch },
  stockRequire: stock,
  officialLinuxArm64Binary: officialLinuxArm64,
  note: 'official optional packages are scratch-only experiment inputs; neither is a production addon for Android',
}, null, 2));
process.exitCode = (stock.loaded || officialLinuxArm64.loaded) ? 0 : 1;
