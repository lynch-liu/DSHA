'use strict';

// Preload for the in-process Android engine. Assigning process.env here runs
// before DSH or any third-party plugin loads and is inherited by the plugin's
// child processes. Android has no writable /tmp; libuv's os.tmpdir() still
// reports /tmp inside the embedded runtime, so plugins must get the app's
// private tmp directory explicitly.

const fs = require('node:fs');
const path = require('node:path');

const home = process.env.DSH_HOME;
if (home) {
    const tmp = path.join(home, 'tmp');
    fs.mkdirSync(tmp, { recursive: true, mode: 0o700 });
    process.env.HOME = home;
    process.env.TMPDIR = tmp;
    process.env.TEMP = tmp;
    process.env.TMP = tmp;
    const os = require('node:os');
    os.tmpdir = () => tmp;
}

const nativeLibDir = process.env.DSH_ANDROID_NATIVE_LIB_DIR;
if (nativeLibDir) {
    const runner = path.join(nativeLibDir, 'libbili_node.so');
    if (fs.existsSync(runner)) {
        process.env.BILLION_CONTEXT_NODE = runner;
    }
}
