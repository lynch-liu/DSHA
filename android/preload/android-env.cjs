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
        // Profile plugin operations spawn pnpm as a child process. The bundled
        // pnpm runs on the same runner; expose it through DSH's launcher-owned
        // package-manager option instead of relying on a PATH `pnpm` shim.
        const pnpmEntry = path.join(path.resolve(__dirname, '..'), 'node_modules', 'pnpm', 'bin', 'pnpm.mjs');
        if (fs.existsSync(pnpmEntry)) {
            process.env.DSH_DESKTOP_NODE_EXECUTABLE = runner;
            process.env.NODE = runner;
            globalThis.__dshaAndroidCliOptions = {
                packageManager: {
                    command: runner,
                    args: [pnpmEntry],
                    env: {
                        DSH_DESKTOP_NODE_EXECUTABLE: runner,
                        NODE: runner,
                        PATH: `${nativeLibDir}${path.delimiter}${process.env.PATH ?? ''}`,
                    },
                },
            };
            // dsh-market re-invokes the CLI via process.argv[1] and
            // process.execPath. The embedded engine reports "dsh" as argv0 and
            // app_process64 as execPath, which cannot launch the staged CLI.
            // Publish the app's runner and an extensionless wrapper that loads
            // this preload, so the child also receives the pnpm invocation.
            const selfEntry = path.join(__dirname, 'dsh');
            if (fs.existsSync(selfEntry)) {
                process.execPath = runner;
                process.argv[1] = selfEntry;
            }
        }
    }
}
