'use strict';

// Runtime ABI probe for T001-X64. This calls process.dlopen explicitly,
// then invokes both exported N-API functions from the loaded module.
const fs = require('node:fs');

const addonPath = process.argv[2];
if (!addonPath) {
  console.error('usage: node-runner check-addon.js <absolute-addon-path>');
  process.exit(2);
}

const report = {
  node: process.version,
  arch: process.arch,
  platform: process.platform,
  modulesAbi: process.versions.modules,
  napi: process.versions.napi,
  v8: process.versions.v8,
  addonPath,
  addonBytes: fs.statSync(addonPath).size,
};

try {
  const mod = { exports: {} };
  process.dlopen(mod, addonPath);
  report.exportKeys = Object.keys(mod.exports);
  report.hello = mod.exports.hello();
  report.version = mod.exports.version();
  report.dlopen = 'ok';
  report.helloIsWorld = report.hello === 'world';
  console.log('T001_X64_ADDON_RESULT ' + JSON.stringify(report));
  if (!report.helloIsWorld) process.exitCode = 1;
} catch (err) {
  report.dlopen = 'failed';
  report.error = {
    name: err && err.name,
    code: err && err.code,
    message: err && err.message,
  };
  console.log('T001_X64_ADDON_RESULT ' + JSON.stringify(report));
  process.exitCode = 1;
}
