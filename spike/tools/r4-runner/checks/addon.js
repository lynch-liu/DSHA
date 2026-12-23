'use strict';

// Tier 2 capability check. The staged addon is a scratch ARM64 N-API addon
// rebuilt from T001's hello-addon.c with an explicit DT_NEEDED libnode.so.
// It proves dlopen + N-API, not the compatibility of any production addon.
const path = require('node:path');
const addonPath = path.resolve(__dirname, '../native/arm64-v8a/hello-addon.node');

try {
  const addon = require(addonPath);
  const called = {
    hello: addon.hello(),
    version: addon.version(),
  };
  console.log('ADDON_LOADED ' + JSON.stringify({
    path: addonPath,
    arch: process.arch,
    keys: Object.keys(addon),
    called,
  }));
} catch (err) {
  console.error('ADDON_LOAD_FAILED ' + JSON.stringify({
    path: addonPath,
    arch: process.arch,
    name: err && err.name,
    code: err && err.code,
    message: err && err.message,
  }));
  process.exitCode = 1;
}
