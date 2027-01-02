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

// ---- M4.1 linker64 穿墙（D-12）：PATH 透明层（只增不改，上方预加载逻辑不动） ----
// DSH_HOME/bin 下的动态二进制（ELF ET_DYN）经 /system/bin/linker64 运行：
// targetSdk 36 下 app 私有目录二进制 execve 被 W^X/execute_no_trans neverallow 挡
// （直跑 error=13，spike T1/T4），linker64 以 system 域身份 mmap 加载目标、exit
// code 透传（spike T2：API35 模拟器 + API37 真机双验证 exit=42 全绿，见
// repo/spike/execwall/REPORT.md）。
// 透明做法：monkey-patch child_process 的 spawn/spawnSync/exec/execFile(
// Sync)——解析出的目标若是 DSH_HOME/bin 下的动态 ELF，改写为 linker64 包装，
// node child_process.spawn 与插件裸 exec 零改动受益；静态二进制（ET_EXEC）与
// nativeLibraryDir 二进制行为不变（spike T4/T5 口径：静态直跑撞墙属既有行为，
// 本层不接管；nativeLibraryDir 出口由上方 BILLION_CONTEXT_NODE 块保持）。

const homeBin = home ? path.join(home, 'bin') : null;
if (homeBin !== null && fs.existsSync(homeBin)) {
    // PATH 透明层：让 DSH_HOME/bin 下的工具可被裸 spawn/exec 找到
    // （动态者随后被包装为 linker64 运行，静态者按原样直跑）。
    process.env.PATH = homeBin + path.delimiter + (process.env.PATH ?? '');
}

const LINKER64 = '/system/bin/linker64';

/** 读取 ELF e_type：2 = ET_EXEC（静态），3 = ET_DYN（动态/PIE）；非 ELF/读失败返回 null。 */
function readElfType(filePath) {
    try {
        const buf = Buffer.alloc(24);
        const fd = fs.openSync(filePath, 'r');
        try {
            if (fs.readSync(fd, buf, 0, 24, 0) < 20) return null;
            if (buf.readUInt32BE(0) !== 0x7f454c46) return null; // \x7fELF
            return buf.readUInt16LE(16); // e_type
        } finally {
            fs.closeSync(fd);
        }
    } catch (_) {
        return null;
    }
}

const isDynamicElf = (p) => readElfType(p) === 3;

// ---- M4.3 proot rootfs 透明层（只增不改，上方 linker64 层不动） ----
// rootfs 内的二进制请求（如 /bin/dash、/bin/apt-stub）改写 proot 包装：
//   linker64 <proot_dynamic> -0 -b /system/bin/linker64:/system/bin/linker64 -r <rootfs> <guest> <args...>
// 注意：termux proot fork 不识别 '--'（cli.c unknown option），且必须绑定
// /system/bin/linker64 并传入 guest 路径（如 /bin/dash），与 DeviceShell.prootLaunch 口径一致。
// 插件无感：裸 spawn('/bin/dash') 或 spawn('dash') 被透明层拦截，rootfs 内命中即改写。
// nativeLibraryDir 直跑路径不变（上方 BILLION_CONTEXT_NODE 块保持）。
// PROOT_SPIKE_FORCE_INTERP=1 全局设置：proot_spike build 据此走真实解释器 execve 路线
// （仅影响 proot_spike build；其他二进制忽略此 env）。

const rootfsDir = home ? path.join(home, 'rootfs') : null;
const rootfsBinDir = rootfsDir ? path.join(rootfsDir, 'bin') : null;

/** 把 dir 前置进 LD_LIBRARY_PATH（不覆盖已有段、幂等去重），供 proot_dynamic 解析同目录 libtalloc.so。 */
function prependLdLibraryPath(cur, dir) {
    if (!dir) return cur || '';
    const parts = (cur || '').split(':').filter(Boolean);
    if (parts.includes(dir)) return cur;
    return parts.length > 0 ? `${dir}:${cur}` : dir;
}

/** 为被 rootfs/proot 包装的子进程补齐 LD_LIBRARY_PATH / PROOT_* 环境变量（含显式 options.env 场景）。 */
function withProotEnv(options) {
    if (!options || !options.env) return options;
    const env = { ...options.env };
    if (homeBin) env.LD_LIBRARY_PATH = prependLdLibraryPath(env.LD_LIBRARY_PATH, homeBin);
    if (!env.PROOT_SPIKE_FORCE_INTERP) env.PROOT_SPIKE_FORCE_INTERP = '1';
    if (home && !env.PROOT_TMP_DIR) env.PROOT_TMP_DIR = path.join(home, 'tmp');
    return { ...options, env };
}

if (homeBin) {
    process.env.LD_LIBRARY_PATH = prependLdLibraryPath(process.env.LD_LIBRARY_PATH, homeBin);
}
if (rootfsDir && fs.existsSync(rootfsDir)) {
    process.env.PROOT_SPIKE_FORCE_INTERP = '1';
    if (home) {
        process.env.PROOT_TMP_DIR = path.join(home, 'tmp');
    }
}

/** 检查文件是否存在且可执行。 */
function isFileExecutable(p) {
    try {
        return fs.statSync(p).isFile() && fs.accessSync(p, fs.constants.X_OK) == null;
    } catch (_) {
        return false;
    }
}

/**
 * 检查请求是否指向 rootfs 内的二进制。
 * 绝对路径（如 /bin/dash）→ 检查 rootfs 下同名；裸名 → 检查 rootfs/bin/<name>。
 * 返回 rootfs guest 内绝对路径（如 /bin/dash）或 null。
 */
function resolveInRootfs(file) {
    if (!rootfsDir || !rootfsBinDir) return null;
    if (typeof file !== 'string' || !file) return null;
    // 绝对路径（如 /bin/dash、/usr/bin/apt-stub）
    if (file.startsWith('/')) {
        const rel = file.slice(1); // bin/dash
        const candidate = path.join(rootfsDir, rel);
        if (isFileExecutable(candidate)) return file;
        return null;
    }
    // 裸名（如 dash、apt-stub）→ 检查 rootfs/bin/<name>
    if (!/[\\/]/.test(file)) {
        const candidate = path.join(rootfsBinDir, file);
        if (isFileExecutable(candidate)) return '/bin/' + file;
    }
    return null;
}

/** proot 二进制绝对路径（DSH_HOME/bin/proot_dynamic）。 */
function prootBinPath() {
    return path.join(homeBin || '', 'proot_dynamic');
}

/**
 * rootfs 包装：file + args → 若目标是 rootfs 内二进制，返回
 * { command: linker64, args: [proot, -0, -b, /system/bin/linker64:/system/bin/linker64, -r, rootfs, guestPath, ...args] }；
 * 否则 null。与 wrapBinaryCommand（DSH_HOME/bin 动态 ELF → linker64）并列，互不干扰。
 */
function wrapRootfsCommand(file, args) {
    if (typeof file !== 'string' || !file) return null;
    const guestPath = resolveInRootfs(file);
    if (guestPath === null) return null;
    return {
        command: LINKER64,
        args: [
            prootBinPath(),
            '-0',
            '-b', '/system/bin/linker64:/system/bin/linker64',
            '-r', rootfsDir,
            guestPath,
            ...(args || []),
        ],
    };
}

/** exec 系（shell 字符串命令）rootfs 包装：取首个 token，若指向 rootfs 内二进制则改写 proot 包装。 */
function wrapRootfsCommandFromShell(command) {
    if (typeof command !== 'string' || !command.trim()) return null;
    const trimmed = command.trim();
    const firstEnd = trimmed.search(/\s/);
    const first = firstEnd === -1 ? trimmed : trimmed.slice(0, firstEnd);
    const rest = firstEnd === -1 ? '' : trimmed.slice(firstEnd).trim();
    const wrapped = wrapRootfsCommand(first, []);
    if (wrapped === null) return null;
    // 拼成 shell 字符串形态：linker64 proot -0 -b /system/bin/linker64:/system/bin/linker64 -r rootfs guest rest
    const parts = [wrapped.command, ...wrapped.args];
    if (rest) parts.push(rest);
    return parts.join(' ');
}

/** node/libuv 语义：无分隔符的命令沿 PATH 找第一个可执行文件；有分隔符按路径处理。 */
function resolveOnPath(command) {
    if (/[\\/]/.test(command)) return null; // 已是路径，交给调用方按路径判定
    for (const dir of (process.env.PATH || '').split(path.delimiter)) {
        if (!dir) continue;
        const candidate = path.join(dir, command);
        try {
            if (fs.statSync(candidate).isFile() &&
                fs.accessSync(candidate, fs.constants.X_OK) == null) {
                return candidate;
            }
        } catch (_) { /* 继续找下一个 PATH 目录 */ }
    }
    return null;
}

/** 目标是否位于 DSH_HOME/bin（本层只管这一处，其余路径/nativeLibraryDir 不动）。 */
const isUnderHomeBin = (p) => homeBin !== null && p.startsWith(homeBin + path.sep);

/**
 * PATH 透明层核心：file（命令，可为路径或裸名）+ args → 若目标是 DSH_HOME/bin
 * 下的动态 ELF，返回 { command: linker64, args: [target, ...args] }；否则 null
 * （调用方按原样执行，静态/脚本/nativeLibraryDir 行为不变）。
 */
function wrapBinaryCommand(file, args) {
    if (typeof file !== 'string' || !file) return null;
    const target = /[\\/]/.test(file) ? file : resolveOnPath(file);
    if (target === null || !isUnderHomeBin(target)) return null;
    if (!isDynamicElf(target)) return null;
    return { command: LINKER64, args: [target, ...(args || [])] };
}

/** exec 系（shell 字符串命令）包装：取首个 token 判定，命中则改写为 `linker64 <target> <rest>`。 */
function wrapShellCommand(command) {
    if (typeof command !== 'string' || !command.trim()) return null;
    const trimmed = command.trim();
    const firstEnd = trimmed.search(/\s/);
    const first = firstEnd === -1 ? trimmed : trimmed.slice(0, firstEnd);
    const rest = firstEnd === -1 ? '' : trimmed.slice(firstEnd);
    const target = /[\\/]/.test(first) ? first : resolveOnPath(first);
    if (target === null || !isUnderHomeBin(target) || !isDynamicElf(target)) return null;
    return `${LINKER64} ${target}${rest}`;
}

/** 归一化 spawn/execFile 系调用形态：spawn(file[, args][, options]) / spawn(options)。 */
function normalizeSpawnCall(a) {
    let file = a[0], args = a[1], options = a[2];
    if (file !== null && typeof file === 'object') {
        options = file;
        args = file.args || [];
        file = file.file;
    }
    if (args !== null && typeof args === 'object' && !Array.isArray(args)) {
        options = args;
        args = [];
    }
    return { file: file || '', args: Array.isArray(args) ? args : [], options: options || undefined };
}

// monkey-patch child_process：插件裸 spawn/exec 与 node child_process.spawn
// 全部透明走 linker64（仅 DSH_HOME/bin 动态 ELF）+ rootfs 包装（rootfs 内二进制 → proot）。
// 调用方零改动。
try {
    const childProcess = require('node:child_process');
    const patchedSpawn = (orig) => function (...a) {
        const norm = normalizeSpawnCall(a);
        // M4.3：rootfs 内二进制优先改写 proot 包装（nativeLibraryDir/DSH_HOME/bin 不变）
        const rootfsWrapped = wrapRootfsCommand(norm.file, norm.args);
        if (rootfsWrapped !== null) return orig(rootfsWrapped.command, rootfsWrapped.args, withProotEnv(norm.options));
        const wrapped = wrapBinaryCommand(norm.file, norm.args);
        if (wrapped !== null) return orig(wrapped.command, wrapped.args, norm.options);
        return orig(...a);
    };
    const patchedStringCmd = (orig) => function (command, ...rest) {
        // M4.3：rootfs 内二进制优先改写 proot 包装
        const rootfsWrapped = wrapRootfsCommandFromShell(command);
        if (rootfsWrapped !== null) {
            if (rest.length > 0 && rest[0] && typeof rest[0] === 'object' && rest[0].env) {
                rest = [withProotEnv(rest[0]), ...rest.slice(1)];
            }
            return orig(rootfsWrapped, ...rest);
        }
        const wrapped = wrapShellCommand(command);
        if (wrapped !== null) return orig(wrapped, ...rest);
        return orig(command, ...rest);
    };
    childProcess.spawn = patchedSpawn(childProcess.spawn);
    childProcess.spawnSync = patchedSpawn(childProcess.spawnSync);
    childProcess.execFile = patchedSpawn(childProcess.execFile);
    childProcess.execFileSync = patchedSpawn(childProcess.execFileSync);
    childProcess.exec = patchedStringCmd(childProcess.exec);
    childProcess.execSync = patchedStringCmd(childProcess.execSync);
} catch (_) {
    // 透明层失败不得影响预加载主流程（nativeLibraryDir 出口不受牵连）
}

// ---- BUG-UPGRADE-1 / SELinux hardlink 兜底（全进程纵深防御） ----
// Android SELinux untrusted_app 策略禁止在 app_data_file 内执行 link(2)（返回 EACCES，
// Find N3 ColorOS 17 / 一加实测打断会话持久化）。t84 已修 dsh-session-persistence，
// 此处在 preload 侧为所有核心包及第三方插件提供语义忠实的 fs.link/linkSync/promises.link
// 兜底：保留源文件不动，目标已存在时仍按 O_EXCL 返回 EEXIST，再用 sibling tmp + rename
// 原子提交完整内容；仅在原 link() 报 EACCES/EPERM/ENOSYS/ENOTSUP/EOPNOTSUPP 时介入。
try {
    const LINK_FALLBACK_CODES = new Set(['EACCES', 'EPERM', 'ENOSYS', 'ENOTSUP', 'EOPNOTSUPP']);
    let linkSeq = 0;
    const toPathStr = (p) => (p instanceof URL ? require('node:url').fileURLToPath(p) : String(p));
    const siblingTmp = (dst) =>
        path.join(path.dirname(dst), `.dsha-link-${process.pid}-${++linkSeq}.tmp`);

    const origLinkSync = fs.linkSync.bind(fs);
    const origLink = fs.link.bind(fs);
    const origPromisesLink = fs.promises.link.bind(fs.promises);

    function fallbackLinkSync(existingPath, newPath, origErr) {
        const src = toPathStr(existingPath);
        const dst = toPathStr(newPath);
        let st;
        try { st = fs.lstatSync(src); } catch (_) { throw origErr; }
        if (st.isDirectory()) throw origErr;
        if (st.isSymbolicLink()) {
            fs.symlinkSync(fs.readlinkSync(src), dst);
            return;
        }
        const tmp = siblingTmp(dst);
        let reserved = false;
        try {
            fs.copyFileSync(src, tmp);
            const fd = fs.openSync(dst, fs.constants.O_WRONLY | fs.constants.O_CREAT | fs.constants.O_EXCL, st.mode & 0o777);
            reserved = true;
            fs.closeSync(fd);
            fs.renameSync(tmp, dst);
        } catch (err) {
            try { fs.unlinkSync(tmp); } catch (_) {}
            if (reserved) { try { fs.unlinkSync(dst); } catch (_) {} }
            throw err;
        }
    }

    async function fallbackLinkAsync(existingPath, newPath, origErr) {
        const src = toPathStr(existingPath);
        const dst = toPathStr(newPath);
        let st;
        try { st = await fs.promises.lstat(src); } catch (_) { throw origErr; }
        if (st.isDirectory()) throw origErr;
        if (st.isSymbolicLink()) {
            await fs.promises.symlink(await fs.promises.readlink(src), dst);
            return;
        }
        const tmp = siblingTmp(dst);
        let reserved = false;
        try {
            await fs.promises.copyFile(src, tmp);
            const handle = await fs.promises.open(dst, 'wx', st.mode & 0o777);
            reserved = true;
            await handle.close();
            await fs.promises.rename(tmp, dst);
        } catch (err) {
            await fs.promises.rm(tmp, { force: true }).catch(() => {});
            if (reserved) await fs.promises.rm(dst, { force: true }).catch(() => {});
            throw err;
        }
    }

    fs.linkSync = function linkSync(existingPath, newPath) {
        try {
            return origLinkSync(existingPath, newPath);
        } catch (err) {
            if (!err || !LINK_FALLBACK_CODES.has(err.code)) throw err;
            return fallbackLinkSync(existingPath, newPath, err);
        }
    };

    fs.promises.link = async function link(existingPath, newPath) {
        try {
            return await origPromisesLink(existingPath, newPath);
        } catch (err) {
            if (!err || !LINK_FALLBACK_CODES.has(err.code)) throw err;
            return await fallbackLinkAsync(existingPath, newPath, err);
        }
    };

    fs.link = function link(existingPath, newPath, callback) {
        origLink(existingPath, newPath, (err) => {
            if (!err || !LINK_FALLBACK_CODES.has(err.code)) return callback(err);
            fallbackLinkAsync(existingPath, newPath, err).then(() => callback(null), (e) => callback(e));
        });
    };

    try {
        require('node:module').syncBuiltinESMExports();
    } catch (_) {}
} catch (_) {
    // hardlink 兜底注册失败不得影响预加载主流程
}
