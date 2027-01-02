#!/usr/bin/env node
// BUG-UPGRADE-1 / SELinux hardlink fallback 自测（验证 android/preload/android-env.cjs）
// 模拟 Android SELinux untrusted_app 策略让原 fs.link/linkSync/promises.link 返回 EACCES，
// 断言 preload 兜底完整保留源文件、保留 EEXIST 语义、正确提交目标、不吞 ENOENT/EISDIR，
// 且通过 module.syncBuiltinESMExports() 覆盖 ESM `import { link } from 'node:fs/promises'`。
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { pathToFileURL } = require('node:url');

let pass = 0, fail = 0;
function ok(cond, msg, detail = '') {
    if (cond) { pass++; console.log('  PASS: ' + msg); }
    else { fail++; console.error('  FAIL: ' + msg + (detail ? ' :: ' + detail : '')); }
}

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'dsha-link-test-'));
process.env.DSH_HOME = tmpDir;

// 在加载 android-env.cjs 之前注入模拟 Android SELinux EACCES 的底层 link()
function makeEacces(src, dst) {
    const e = new Error(`EACCES: permission denied, link '${src}' -> '${dst}'`);
    e.code = 'EACCES';
    e.errno = -13;
    e.syscall = 'link';
    return e;
}

fs.linkSync = (src, dst) => {
    if (!fs.existsSync(src)) {
        const e = new Error(`ENOENT: no such file, link '${src}'`);
        e.code = 'ENOENT';
        throw e;
    }
    throw makeEacces(src, dst);
};
fs.promises.link = async (src, dst) => {
    if (!fs.existsSync(src)) {
        const e = new Error(`ENOENT: no such file, link '${src}'`);
        e.code = 'ENOENT';
        throw e;
    }
    throw makeEacces(src, dst);
};
fs.link = (src, dst, cb) => {
    if (!fs.existsSync(src)) {
        const e = new Error(`ENOENT: no such file, link '${src}'`);
        e.code = 'ENOENT';
        return process.nextTick(() => cb(e));
    }
    return process.nextTick(() => cb(makeEacces(src, dst)));
};

// 加载 preload（注册兜底并 syncBuiltinESMExports）
require(path.join(__dirname, '..', 'preload', 'android-env.cjs'));

async function main() {
    try {
        // 1) fs.linkSync：EACCES 下回退，源保留，目标内容完整
        const src1 = path.join(tmpDir, 's1.tmp');
        const dst1 = path.join(tmpDir, 's1.final');
        fs.writeFileSync(src1, 'session-payload-v1');
        fs.linkSync(src1, dst1);
        ok(fs.readFileSync(dst1, 'utf8') === 'session-payload-v1', 'linkSync fallback copies full payload');
        ok(fs.readFileSync(src1, 'utf8') === 'session-payload-v1', 'linkSync fallback keeps source intact');

        // 2) fs.linkSync 碰撞：目标已存在必须报 EEXIST 且绝不覆盖
        const src2 = path.join(tmpDir, 's2.tmp');
        fs.writeFileSync(src2, 'new-overwrite-attempt');
        let eexistSync = false;
        try {
            fs.linkSync(src2, dst1);
        } catch (e) {
            eexistSync = e && e.code === 'EEXIST';
        }
        ok(eexistSync, 'linkSync fallback throws EEXIST when target exists');
        ok(fs.readFileSync(dst1, 'utf8') === 'session-payload-v1', 'linkSync collision never overwrites target');

        // 3) fs.promises.link：EACCES 下回退 + EEXIST 保护
        const src3 = path.join(tmpDir, 's3.tmp');
        const dst3 = path.join(tmpDir, 's3.final');
        fs.writeFileSync(src3, 'async-session-payload');
        await fs.promises.link(src3, dst3);
        ok(fs.readFileSync(dst3, 'utf8') === 'async-session-payload', 'promises.link fallback publishes payload');
        ok(fs.existsSync(src3), 'promises.link fallback keeps source intact');
        let eexistAsync = false;
        try {
            await fs.promises.link(src2, dst3);
        } catch (e) {
            eexistAsync = e && e.code === 'EEXIST';
        }
        ok(eexistAsync, 'promises.link fallback throws EEXIST when target exists');
        ok(fs.readFileSync(dst3, 'utf8') === 'async-session-payload', 'promises.link collision never overwrites target');

        // 4) ESM named export: `import { link } from 'node:fs/promises'`
        const esmFsPromises = await import('node:fs/promises');
        const src4 = path.join(tmpDir, 's4.tmp');
        const dst4 = path.join(tmpDir, 's4.final');
        fs.writeFileSync(src4, 'esm-session-payload');
        await esmFsPromises.link(src4, dst4);
        ok(fs.readFileSync(dst4, 'utf8') === 'esm-session-payload', 'ESM import { link } from node:fs/promises gets fallback');

        // 5) callback fs.link
        const src5 = path.join(tmpDir, 's5.tmp');
        const dst5 = path.join(tmpDir, 's5.final');
        fs.writeFileSync(src5, 'cb-payload');
        await new Promise((resolve, reject) => fs.link(src5, dst5, (err) => (err ? reject(err) : resolve())));
        ok(fs.readFileSync(dst5, 'utf8') === 'cb-payload', 'callback fs.link fallback works');

        // 6) ENOENT 不被吞掉
        let enoentCode = null;
        try {
            await fs.promises.link(path.join(tmpDir, 'missing.tmp'), path.join(tmpDir, 'missing.final'));
        } catch (e) {
            enoentCode = e && e.code;
        }
        ok(enoentCode === 'ENOENT', 'non-EACCES error (ENOENT) propagates unchanged', String(enoentCode));

        // 7) 目录硬链仍报错（不伪造目录拷贝）
        const dirSrc = path.join(tmpDir, 'adir');
        fs.mkdirSync(dirSrc);
        let dirErrCode = null;
        try {
            fs.linkSync(dirSrc, path.join(tmpDir, 'adir-link'));
        } catch (e) {
            dirErrCode = e && e.code;
        }
        ok(dirErrCode === 'EACCES', 'directory link still throws original EACCES', String(dirErrCode));

        // 8) URL 路径参数支持
        const srcUrl = path.join(tmpDir, 's6.tmp');
        const dstUrl = path.join(tmpDir, 's6.final');
        fs.writeFileSync(srcUrl, 'url-payload');
        await fs.promises.link(pathToFileURL(srcUrl), pathToFileURL(dstUrl));
        ok(fs.readFileSync(dstUrl, 'utf8') === 'url-payload', 'URL path arguments supported');

        // 9) 无残留 .dsha-link-*.tmp 文件
        const leftovers = fs.readdirSync(tmpDir).filter((n) => n.startsWith('.dsha-link-'));
        ok(leftovers.length === 0, 'no leftover .dsha-link-*.tmp files', leftovers.join(','));
    } finally {
        fs.rmSync(tmpDir, { recursive: true, force: true });
    }
    console.log(`=== android-env link 自测: ${pass}/${pass + fail} PASS ===`);
    process.exit(fail === 0 ? 0 : 1);
}

main().catch((err) => {
    console.error(err);
    fs.rmSync(tmpDir, { recursive: true, force: true });
    process.exit(1);
});
