#!/usr/bin/env node
// Regression tests for android-env.cjs child_process wrappers, ELF validation,
// homeBin boundary checks, shell command tokenization, and __dshaOpenNativePath.
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const vm = require('node:vm');
const childProcess = require('node:child_process');

let pass = 0;
let fail = 0;
function ok(cond, msg, detail = '') {
    if (cond) { pass++; console.log('  PASS: ' + msg); }
    else { fail++; console.error('  FAIL: ' + msg + (detail ? ' :: ' + detail : '')); }
}

function makeElfHeader({ elfClass = 2, eType = 3, eMachine = 0x00b7 }) {
    const buf = Buffer.alloc(64, 0);
    buf.writeUInt32BE(0x7f454c46, 0); // \x7fELF
    buf[4] = elfClass;                // 1=32-bit, 2=64-bit
    buf[5] = 1;                       // little endian
    buf.writeUInt16LE(eType, 16);     // 2=ET_EXEC, 3=ET_DYN
    buf.writeUInt16LE(eMachine, 18);  // 0x00b7=arm64, 0x003e=x64
    return buf;
}

const hostMachine = process.arch === 'arm64' ? 0x00b7 : (process.arch === 'x64' ? 0x003e : 0x00b7);
const wrongMachine = hostMachine === 0x00b7 ? 0x003e : 0x00b7;

const tmpHome = fs.mkdtempSync(path.join(os.tmpdir(), 'dsha-env-spawn-'));
const homeBin = path.join(tmpHome, 'bin');
const rootfsBin = path.join(tmpHome, 'rootfs', 'bin');
const outsideDir = fs.mkdtempSync(path.join(os.tmpdir(), 'dsha-env-out-'));
fs.mkdirSync(homeBin, { recursive: true });
fs.mkdirSync(rootfsBin, { recursive: true });

const validDyn = path.join(homeBin, 'dyn_ok');
const bad32 = path.join(homeBin, 'bad_32');
const badArch = path.join(homeBin, 'bad_arch');
const spacedDir = path.join(homeBin, 'dir with spaces');
fs.mkdirSync(spacedDir, { recursive: true });
const spacedDyn = path.join(spacedDir, 'tool');
const outsideDyn = path.join(outsideDir, 'outside_ok');
const rootfsDash = path.join(rootfsBin, 'dash');

fs.writeFileSync(validDyn, makeElfHeader({ elfClass: 2, eType: 3, eMachine: hostMachine }));
fs.writeFileSync(bad32, makeElfHeader({ elfClass: 1, eType: 3, eMachine: hostMachine }));
fs.writeFileSync(badArch, makeElfHeader({ elfClass: 2, eType: 3, eMachine: wrongMachine }));
fs.writeFileSync(spacedDyn, makeElfHeader({ elfClass: 2, eType: 3, eMachine: hostMachine }));
fs.writeFileSync(outsideDyn, makeElfHeader({ elfClass: 2, eType: 3, eMachine: hostMachine }));
fs.writeFileSync(rootfsDash, '#!/bin/sh\necho dash\n');
try {
    fs.chmodSync(validDyn, 0o755);
    fs.chmodSync(spacedDyn, 0o755);
    fs.chmodSync(rootfsDash, 0o755);
} catch (_) {}

const envSrc = fs.readFileSync(path.join(__dirname, '..', 'preload', 'android-env.cjs'), 'utf8');

async function main() {
    try {
        // 1) Isolated VM tests for helper functions (readElfType, isUnderHomeBin, wrapShellCommand)
        const sElf = envSrc.indexOf('const LINKER64 =');
        const sPatch = envSrc.indexOf('// monkey-patch child_process');
        ok(sElf > 0 && sPatch > sElf, 'extracted helper slice from android-env.cjs');
        const helperCode = envSrc.slice(sElf, sPatch);
        const mod = { exports: {} };
        const helperCtx = {
            module: mod,
            exports: mod.exports,
            require: (m) => (m === 'node:fs' ? fs : m === 'node:path' ? path : null),
            process: { arch: process.arch, env: { DSH_HOME: tmpHome, PATH: homeBin } },
            Buffer,
            fs,
            path,
            console,
            home: tmpHome,
            homeBin,
        };
        vm.runInNewContext(
            `${helperCode}\nmodule.exports = { readElfType, isDynamicElf, isUnderHomeBin, wrapShellCommand, splitLeadingShellCommand };`,
            helperCtx,
        );
        const { readElfType, isDynamicElf, isUnderHomeBin, wrapShellCommand } = helperCtx.module.exports;

        ok(readElfType(validDyn) === 3 && isDynamicElf(validDyn) === true, 'readElfType accepts 64-bit host-arch ET_DYN ELF');
        ok(readElfType(bad32) === null && isDynamicElf(bad32) === false, 'readElfType rejects 32-bit ELF (EI_CLASS=1)');
        ok(readElfType(badArch) === null && isDynamicElf(badArch) === false, 'readElfType rejects mismatched e_machine ELF');

        ok(isUnderHomeBin(validDyn) === true, 'isUnderHomeBin accepts file inside DSH_HOME/bin');
        ok(isUnderHomeBin(outsideDyn) === false, 'isUnderHomeBin rejects file outside DSH_HOME/bin');
        const traversal = path.join(homeBin, '..', '..', path.basename(outsideDir), 'outside_ok');
        ok(isUnderHomeBin(traversal) === false, 'isUnderHomeBin rejects ../ path traversal');

        const envPrefixWrapped = wrapShellCommand(`FOO=1 BAR="a b" ${validDyn} --flag`);
        ok(
            envPrefixWrapped === `FOO=1 BAR="a b" /system/bin/linker64 ${validDyn} --flag`,
            'wrapShellCommand preserves leading env assignments',
            String(envPrefixWrapped),
        );

        const quotedWrapped = wrapShellCommand(`"${spacedDyn}" arg1 | grep x`);
        ok(
            quotedWrapped === `/system/bin/linker64 "${spacedDyn}" arg1 | grep x`,
            'wrapShellCommand handles quoted path with spaces and preserves pipe',
            String(quotedWrapped),
        );

        // 2) Full preload test: patchedExecFile forwards callback across ALL overloads + __dshaOpenNativePath
        const capturedCalls = [];
        const origExecFile = childProcess.execFile;
        const origStdoutWrite = process.stdout.write.bind(process.stdout);
        const writtenLines = [];

        childProcess.execFile = function stubExecFile(...a) {
            capturedCalls.push(a);
            const cb = a[a.length - 1];
            if (typeof cb === 'function') cb(null, 'ok', '');
            return { fake: true };
        };

        const prevDshHome = process.env.DSH_HOME;
        process.env.DSH_HOME = tmpHome;
        // Fresh load of android-env.cjs
        const preloadPath = require.resolve(path.join(__dirname, '..', 'preload', 'android-env.cjs'));
        delete require.cache[preloadPath];
        require(preloadPath);

        try {
            // (file, cb)
            let cb1 = false;
            childProcess.execFile(validDyn, () => { cb1 = true; });
            ok(cb1 && capturedCalls.at(-1)[0] === '/system/bin/linker64', 'execFile(file, cb) wraps and calls cb');

            // (file, args, cb)
            let cb2 = false;
            childProcess.execFile(validDyn, ['--v'], () => { cb2 = true; });
            ok(cb2 && capturedCalls.at(-1)[0] === '/system/bin/linker64' && capturedCalls.at(-1)[1][1] === '--v', 'execFile(file, args, cb) wraps and calls cb');

            // (file, options, cb)
            let cb3 = false;
            childProcess.execFile(validDyn, { timeout: 1000 }, () => { cb3 = true; });
            ok(cb3 && capturedCalls.at(-1)[0] === '/system/bin/linker64' && capturedCalls.at(-1)[2]?.timeout === 1000, 'execFile(file, options, cb) wraps and calls cb');

            // (file, args, options, cb)
            let cb4 = false;
            childProcess.execFile(validDyn, ['hi'], { timeout: 2000 }, () => { cb4 = true; });
            ok(cb4 && capturedCalls.at(-1)[0] === '/system/bin/linker64' && capturedCalls.at(-1)[2]?.timeout === 2000, 'execFile(file, args, options, cb) wraps and calls cb');

            // rootfs execFile(file, args, options, cb)
            let cb5 = false;
            childProcess.execFile('dash', ['-c', 'echo 1'], { env: { X: '1' } }, () => { cb5 = true; });
            ok(
                cb5 &&
                capturedCalls.at(-1)[0] === '/system/bin/linker64' &&
                capturedCalls.at(-1)[1][0].endsWith('proot_dynamic') &&
                capturedCalls.at(-1)[2]?.env?.PROOT_SPIKE_FORCE_INTERP === '1',
                'execFile(rootfs binary, args, opts, cb) wraps proot and calls cb',
            );

            // __dshaOpenNativePath
            process.stdout.write = (chunk) => {
                writtenLines.push(String(chunk));
                return true;
            };
            await globalThis.__dshaOpenNativePath(validDyn, 'text-editor');
            process.stdout.write = origStdoutWrite;
            const parsed = JSON.parse((writtenLines[0] || '').trim());
            ok(
                parsed.method === 'android/host/open_file' &&
                parsed.params.path === path.resolve(validDyn) &&
                parsed.params.intent === 'text-editor',
                '__dshaOpenNativePath emits android/host/open_file JSON line',
                writtenLines[0],
            );

            let missingCode = null;
            try {
                await globalThis.__dshaOpenNativePath(path.join(tmpHome, 'does-not-exist.yml'));
            } catch (err) {
                missingCode = err && err.code;
            }
            ok(missingCode === 'ENOENT', '__dshaOpenNativePath rejects missing file with ENOENT', String(missingCode));
        } finally {
            process.stdout.write = origStdoutWrite;
            childProcess.execFile = origExecFile;
            if (prevDshHome === undefined) delete process.env.DSH_HOME;
            else process.env.DSH_HOME = prevDshHome;
        }
    } finally {
        fs.rmSync(tmpHome, { recursive: true, force: true });
        fs.rmSync(outsideDir, { recursive: true, force: true });
    }
    console.log(`=== android-env spawn/elf/open_file 自测: ${pass}/${pass + fail} PASS ===`);
    process.exit(fail === 0 ? 0 : 1);
}

main().catch((err) => {
    console.error(err);
    fs.rmSync(tmpHome, { recursive: true, force: true });
    fs.rmSync(outsideDir, { recursive: true, force: true });
    process.exit(1);
});
