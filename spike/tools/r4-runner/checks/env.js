'use strict';

// Runtime identity plus whether V8 exposes Node's built-in SQLite at startup.
const os = require('node:os');
const report = process.report.getReport();
console.log('RUNTIME_ENV ' + JSON.stringify({
  version: process.version,
  versions: {
    modules: process.versions.modules,
    napi: process.versions.napi,
    v8: process.versions.v8,
    uv: process.versions.uv,
  },
  arch: process.arch,
  platform: process.platform,
  execPath: process.execPath,
  osMachine: os.machine(),
  osArch: os.arch(),
  osRelease: os.release(),
  glibcVersionRuntime: report.header.glibcVersionRuntime || null,
  cwd: process.cwd(),
  engineRootFromWrapper: process.env.DSH_RUNNER_ENGINE_ROOT || null,
  callerPwdFromWrapper: process.env.DSH_RUNNER_CALLER_PWD || null,
  ldLibraryPath: process.env.LD_LIBRARY_PATH || null,
}));
