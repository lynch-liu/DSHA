// t30 VERIFY device matrix: arm64 native-module dlopen status on real device.
// Run as: node-runner <this file>   (cwd = engine dir, so require() resolves node_modules)
const path = require('path');
const fs = require('fs');
const results = [];
function check(name, fn) {
    try {
        const v = fn();
        results.push({ name, status: 'OK', detail: String(v).slice(0, 200) });
    } catch (e) {
        const msg = String((e && e.message) || e);
        const dlopen = /ERR_DLOPEN_FAILED|dlopen|MODULE_NOT_FOUND|Cannot find module/.test(msg);
        results.push({
            name,
            status: dlopen ? 'ERR_DLOPEN_FAILED' : 'ERROR',
            detail: msg.split('\n')[0].slice(0, 200),
        });
    }
}

// 0) runtime sanity
check('process.version', () => process.version);
check('arch', () => process.arch + ' / ' + process.platform);

// 1) built-in node:sqlite (no addon binary needed)
check('node:sqlite (builtin)', () => {
    const { DatabaseSync } = require('node:sqlite');
    const db = new DatabaseSync(':memory:');
    db.exec('CREATE TABLE t (a INT)');
    db.prepare('INSERT INTO t VALUES (?)').run(42);
    const row = db.prepare('SELECT a FROM t').get();
    db.close();
    return 'row=' + JSON.stringify(row);
});

// 2) N-API hello addon shipped in engine prebuilts
check('native/arm64-v8a/hello-addon.node', () => {
    const p = path.join(__dirname, '..', 'native', 'arm64-v8a', 'hello-addon.node');
    process.dlopen({ exports: {} }, p);
    return 'dlopen ok: ' + p;
});

// 3) native addon loader spike packages (JS-only loaders)
check('node-addon-api', () => Object.keys(require('node-addon-api')).length);
check('node-addon-native-custom-loader', () => typeof require('node-addon-native-custom-loader'));
check('node-addon-require-builtin', () => typeof require('node-addon-require-builtin'));

// 4) known native addons — expected ERR_DLOPEN_FAILED (no arm64 binary shipped)
check('node-pty', () => {
    const pty = require('node-pty');
    return typeof pty.native;
});
check('sharp', () => typeof require('sharp').sharp);

console.log(JSON.stringify({ node: process.version, results }, null, 2));
