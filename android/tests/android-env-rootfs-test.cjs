#!/usr/bin/env node
// M4.3 android-env.cjs rootfs 透明层单元自测
// 验证 wrapRootfsCommand / wrapRootfsCommandFromShell 逻辑口径。
// 用法：node repo/android/tests/android-env-rootfs-test.cjs

'use strict';
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

let pass = 0, fail = 0;
function ok(cond, msg) { if (cond) { pass++; console.log('  PASS: ' + msg); } else { fail++; console.log('  FAIL: ' + msg); } }

// ---- 提取 android-env.cjs 中的 rootfs 逻辑函数做隔离测试 ----
// android-env.cjs 是 preload 脚本（模块级执行），不能直接 require。
// 这里用 vm 模块在沙箱中加载，注入 mock fs/path/home。

const vm = require('node:vm');
const ENV_SRC = fs.readFileSync(path.join(__dirname, '..', 'preload', 'android-env.cjs'), 'utf8');

// 从源码中提取 rootfs 相关函数定义（wrapRootfsCommand + wrapRootfsCommandFromShell + resolveInRootfs + isFileExecutable + prootBinPath）
// 用正则抽取函数体（简化：提取从 "const rootfsDir" 到 "wrapRootfsCommandFromShell 函数结束" 的片段）
const fnStart = ENV_SRC.indexOf('const rootfsDir');
const fnEnd = ENV_SRC.indexOf('// monkey-patch child_process');
ok(fnStart > 0 && fnEnd > fnStart, '提取 rootfs 函数片段');

const rootfsCode = ENV_SRC.slice(fnStart, fnEnd);

// 构建沙箱：注入 mock home/rootfs
const tmpHome = fs.mkdtempSync(path.join(os.tmpdir(), 'proot-test-'));
const rootfsDir = path.join(tmpHome, 'rootfs');
const binDir = path.join(rootfsDir, 'bin');
fs.mkdirSync(binDir, { recursive: true });
// 创建假的可执行文件
const fakeBin = path.join(binDir, 'dash');
fs.writeFileSync(fakeBin, '#!/bin/sh\necho dash\n');
fs.chmodSync(fakeBin, 0o755);
const fakeAbs = path.join(rootfsDir, 'bin', 'apt-stub');
fs.writeFileSync(fakeAbs, '#!/bin/sh\necho apt-stub\n');
fs.chmodSync(fakeAbs, 0o755);

const sandbox = {
    process: { env: { DSH_HOME: tmpHome } },
    require: (mod) => {
        if (mod === 'node:fs') return fs;
        if (mod === 'node:path') return path;
        throw new Error('unexpected require: ' + mod);
    },
    path: path,
    fs: fs,
    console: console,
    LINKER64: '/system/bin/linker64',
    home: tmpHome,
    homeBin: path.join(tmpHome, 'bin'),
    rootfsDir: rootfsDir,
    rootfsBinDir: binDir,
};

// 注入 LINKER64（android-env.cjs 顶部已定义，rootfs 代码片段内已含 rootfsDir 等声明）
const wrappedCode = `
const LINKER64 = '/system/bin/linker64';
${rootfsCode}
module.exports = { wrapRootfsCommand, wrapRootfsCommandFromShell, resolveInRootfs, prootBinPath };
`;

try {
    const mod = { exports: {} };
    const ctx = { module: mod, exports: mod.exports, require: sandbox.require, process: sandbox.process, path, fs, console, LINKER64: '/system/bin/linker64', home: tmpHome, homeBin: path.join(tmpHome, 'bin') };
    vm.runInNewContext(wrappedCode + '\nmodule.exports = { wrapRootfsCommand, wrapRootfsCommandFromShell, prependLdLibraryPath, withProotEnv };', ctx, { filename: 'sandbox' });

    const { wrapRootfsCommand, wrapRootfsCommandFromShell, prependLdLibraryPath, withProotEnv } = ctx.module.exports;

    // 测试 1: 裸名 spawn('dash') → rootfs 包装（必须与真机实测 DeviceShell.prootLaunch 口径完全一致：
    // 绑定 linker64、传 guest 路径、禁用 termux proot 不认识的 '--'）
    const r1 = wrapRootfsCommand('dash', ['-c', 'echo hello']);
    ok(r1 !== null, 'wrapRootfsCommand("dash") 命中 rootfs');
    ok(r1 && r1.command === '/system/bin/linker64', 'command = linker64');
    ok(r1 && r1.args[0] === path.join(tmpHome, 'bin', 'proot_dynamic'), 'args[0] = proot_dynamic');
    ok(r1 && r1.args[1] === '-0', 'args[1] = -0');
    ok(r1 && r1.args[2] === '-b', 'args[2] = -b');
    ok(r1 && r1.args[3] === '/system/bin/linker64:/system/bin/linker64', 'args[3] = linker64 bind');
    ok(r1 && r1.args[4] === '-r', 'args[4] = -r');
    ok(r1 && r1.args[5] === rootfsDir, 'args[5] = rootfsDir');
    ok(r1 && !r1.args.includes('--'), '禁止包含 termux proot 不识别的 --');
    ok(r1 && r1.args[6] === '/bin/dash', 'args[6] = guest /bin/dash');
    ok(r1 && r1.args[7] === '-c' && r1.args[8] === 'echo hello', 'args[7..] = guest args');

    // 测试 2: 绝对路径 spawn('/bin/dash') → rootfs 包装
    const r2 = wrapRootfsCommand('/bin/dash', []);
    ok(r2 !== null, 'wrapRootfsCommand("/bin/dash") 命中 rootfs');
    ok(r2 && r2.args[6] === '/bin/dash', 'guest = /bin/dash');

    // 测试 3: 非 rootfs 二进制 → null（nativeLibraryDir 路径不变）
    const r3 = wrapRootfsCommand('/system/bin/sh', []);
    ok(r3 === null, 'wrapRootfsCommand("/system/bin/sh") → null（非 rootfs）');

    // 测试 4: 不存在文件 → null
    const r4 = wrapRootfsCommand('nonexistent', []);
    ok(r4 === null, 'wrapRootfsCommand("nonexistent") → null');

    // 测试 5: wrapRootfsCommandFromShell（exec 字符串命令）
    const s1 = wrapRootfsCommandFromShell('dash -c "echo hello"');
    ok(s1 !== null, 'wrapRootfsCommandFromShell("dash -c ...") 命中 rootfs');
    ok(s1 && s1.includes('proot_dynamic'), 'shell 包装含 proot_dynamic');
    ok(s1 && s1.includes('-0') && s1.includes('-r'), 'shell 包装含 -0 -r');
    ok(s1 && s1.includes('-b /system/bin/linker64:/system/bin/linker64'), 'shell 包装含 linker64 bind');
    ok(s1 && !s1.includes(' -- '), 'shell 包装不含 --');
    ok(s1 && s1.includes('/bin/dash'), 'shell 包装含 guest /bin/dash');
    ok(s1 && s1.includes('-c'), 'shell 包装含 guest args');

    // 测试 6: exec 非 rootfs → null
    const s2 = wrapRootfsCommandFromShell('/system/bin/ls -la');
    ok(s2 === null, 'wrapRootfsCommandFromShell("/system/bin/ls") → null');

    // 测试 7: PROOT_SPIKE_FORCE_INTERP / PROOT_TMP_DIR env 注入（源码级检查）
    const srcHasForceInterp = ENV_SRC.includes("PROOT_SPIKE_FORCE_INTERP");
    const srcHasTmpDir = ENV_SRC.includes("PROOT_TMP_DIR");
    ok(srcHasForceInterp && srcHasTmpDir, 'android-env.cjs 注入 PROOT_SPIKE_FORCE_INTERP=1 与 PROOT_TMP_DIR');

    // 测试 8: LD_LIBRARY_PATH 自动前置 homeBin（供 proot_dynamic 解析 libtalloc.so）
    ok(
        sandbox.process.env.LD_LIBRARY_PATH === path.join(tmpHome, 'bin'),
        'process.env.LD_LIBRARY_PATH 包含 homeBin（libtalloc.so 所在目录）',
    );
    ok(
        prependLdLibraryPath('/a:/b', '/c') === '/c:/a:/b' && prependLdLibraryPath('/c:/a', '/c') === '/c:/a',
        'prependLdLibraryPath 前置且幂等去重',
    );
    const mergedOpts = withProotEnv({ cwd: '/', env: { FOO: '1', LD_LIBRARY_PATH: '/vendor/lib64' } });
    ok(
        mergedOpts.env.FOO === '1' &&
            mergedOpts.env.PROOT_SPIKE_FORCE_INTERP === '1' &&
            mergedOpts.env.PROOT_TMP_DIR === path.join(tmpHome, 'tmp') &&
            mergedOpts.env.LD_LIBRARY_PATH === `${path.join(tmpHome, 'bin')}:/vendor/lib64`,
        'withProotEnv 在显式 options.env 时补齐 LD_LIBRARY_PATH 与 PROOT_* 且不丢原字段',
    );

    // 清理
    fs.rmSync(tmpHome, { recursive: true, force: true });

    console.log('=== android-env rootfs 自测: ' + (fail === 0 ? '全部通过' : '存在失败') + ' ===');
    process.exit(fail === 0 ? 0 : 1);
} catch (e) {
    console.error('  FAIL: 沙箱执行异常: ' + e.message);
    fs.rmSync(tmpHome, { recursive: true, force: true });
    process.exit(1);
}
