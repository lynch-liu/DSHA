#!/usr/bin/env node
// T102 · 真实引擎树装配（release-engine.yml build-engine job 的装配步骤）。
//
// 把上游 dsh 工作区（已 pnpm 安装）装配成扁平引擎树：workspace 包 + 生产依赖闭包
// （BFS 遍历 dependencies/peerDependencies/optionalDependencies）→ 应用构建期补丁
// （ledger 配置 keep=true 的补丁，顺序应用）→ 内联 {}.DSH_CLIENT_VERSION 占位符 →
// 剪枝 .bin/符号链接 → 注入本项目 JS 插件与移动端 bundle → 断言无前端锚点（锚点由
// engine-pack 注入）→ 写根 package.json → 结构与一致性自检。
//
// 零依赖、Node >= 22。与 engine-pack.mjs 同风格：不做任何网络访问，不修改上游源树。
// 用法：
//   node engine/tools/assemble-engine-tree.mjs \
//     --upstream-src <上游工作区目录（含 node_modules）> \
//     --out <引擎树输出目录> \
//     --patches <js/patches 目录> \
//     --ledger-config <js/ledger/dsh-ledger.config.json> \
//     --plugins <仓库根（js/packages/*）> \
//     --expect-upstream-commit <40 位十六进制> \
//     --dsh-version <候选 dsh 版本> \
//     --engine-version <引擎包版本> \
//     [--report <装配报告输出路径>] [--no-install] [--install-cmd <命令...>]
//
// --no-install：复用上游已装好的 node_modules（本地开发）。默认会先执行
// `--pnpm install --frozen-lockfile --ignore-scripts --prod`（CI 路径）。
// --install-cmd：覆盖安装命令（CI 可传 `pnpm install --frozen-lockfile --ignore-scripts --prod`）。
// Windows 上 patch 不在 PATH 时自动回退 Git 自带的
// `C:\Program Files\Git\usr\bin\patch.exe`。

import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { createRequire } from 'node:module';
import process from 'node:process';
import { fileURLToPath } from 'node:url';

const require = createRequire(import.meta.url);
const scriptDir = path.dirname(fileURLToPath(import.meta.url));

function die(message, code = 2) {
  process.stderr.write(`[assemble-engine-tree] 错误: ${message}\n`);
  process.exit(code);
}

function parseArgs(argv) {
  const args = { _: [] };
  for (let i = 0; i < argv.length; i += 1) {
    const a = argv[i];
    if (a.startsWith('--')) {
      const eq = a.indexOf('=');
      if (eq > 2) {
        args[a.slice(2, eq)] = a.slice(eq + 1);
        continue;
      }
      const key = a.slice(2);
      const next = argv[i + 1];
      if (next === undefined || next.startsWith('--')) {
        args[key] = true;
      } else {
        args[key] = next;
        i += 1;
      }
    } else {
      args._.push(a);
    }
  }
  return args;
}

function usage() {
  return `用法: node engine/tools/assemble-engine-tree.mjs \\
  --upstream-src <上游工作区目录（含 node_modules）> \\
  --out <引擎树输出目录> \\
  --patches <js/patches 目录> \\
  --ledger-config <js/ledger/dsh-ledger.config.json> \\
  --plugins <仓库根（js/packages/*）> \\
  --expect-upstream-commit <40 位十六进制> \\
  --dsh-version <候选 dsh 版本> \\
  --engine-version <引擎包版本> \\
  [--report <装配报告输出路径>] [--no-install] [--install-cmd <命令...>] \\
  [--allow-dirty-upstream]
`;
}

const args = parseArgs(process.argv.slice(2));
for (const key of ['upstream-src', 'out', 'patches', 'ledger-config', 'plugins', 'expect-upstream-commit', 'dsh-version', 'engine-version']) {
  if (!args[key]) die(`缺少必需参数 --${key}\n${usage()}`);
}
const UPSTREAM_SRC = path.resolve(args['upstream-src']);
const OUT_DIR = path.resolve(args.out);
const PATCHES_DIR = path.resolve(args.patches);
const LEDGER_CONFIG = path.resolve(args['ledger-config']);
const PLUGINS_ROOT = path.resolve(args.plugins);
// 前端锚点包：装配阶段绝不预置（dist 载荷由 engine-pack 注入），依赖闭包也不得把它拉进来。
const FRONTEND_ANCHOR = '@deepseek-ai/dsh-web-frontend';
const EXPECT_COMMIT = String(args['expect-upstream-commit']).toLowerCase();
const DSH_VERSION = String(args['dsh-version']);
const ENGINE_VERSION = String(args['engine-version']);
const REPORT_PATH = args.report ? path.resolve(args.report) : path.join(OUT_DIR, 'assembly-report.json');
const ALLOW_DIRTY = Boolean(args['allow-dirty-upstream']);
const INSTALL_CMD = args['install-cmd'];

function git( cwd, ...rest) {
  const r = spawnSync('git', ['-C', cwd, ...rest], { encoding: 'utf8', windowsHide: true });
  return { code: r.status, stdout: String(r.stdout || ''), stderr: String(r.stderr || '') };
}

// ── 1. 上游提交核对 ─────────────────────────────────────────────────────────
const expectedCommitRe = /^[0-9a-f]{40}$/;
let upstreamCommit = '';
const upstreamIsGit = fs.existsSync(path.join(UPSTREAM_SRC, '.git'));
if (upstreamIsGit) {
  const head = git(UPSTREAM_SRC, 'rev-parse', 'HEAD');
  if (head.code !== 0) die(`无法读取上游 HEAD（${UPSTREAM_SRC}）：${head.stderr.trim()}`);
  upstreamCommit = head.stdout.trim().toLowerCase();
  if (EXPECT_COMMIT && upstreamCommit !== EXPECT_COMMIT) {
    die(`上游 HEAD ${upstreamCommit} 与期望 ${EXPECT_COMMIT} 不一致（钉住基线漂移）`);
  }
  if (!ALLOW_DIRTY) {
    const status = git(UPSTREAM_SRC, 'status', '--porcelain');
    if (status.code === 0 && status.stdout.trim() !== '') {
      die(`上游工作区不干净（CI 必须 checkout 干净提交）：${status.stdout.trim().split('\n').slice(0, 5).join(' | ')}`);
    }
  }
} else if (EXPECT_COMMIT) {
  // 非 git 源（本地 npm 闭包直装）：--expect-upstream-commit 只用于核对 dist 载荷口径，
  // 装配源本身以 install 清单（package.json + lockfile）钉住版本，HEAD 校验跳过。
  upstreamCommit = `npm-install-${DSH_VERSION}`;
}

// ── 2. 依赖安装（默认） ─────────────────────────────────────────────────────
let installNote = '复用上游已装 node_modules（--no-install）';
if (!args['no-install']) {
  const cmd = INSTALL_CMD || ['pnpm', 'install', '--frozen-lockfile', '--ignore-scripts', '--prod'];
  const r = spawnSync(cmd[0], cmd.slice(1), { cwd: UPSTREAM_SRC, stdio: 'inherit', shell: process.platform === 'win32' && cmd[0] === 'pnpm' });
  if (r.status !== 0) die(`上游依赖安装失败（exit ${r.status}）`);
  installNote = `已执行 ${cmd.join(' ')}`;
}

const UPSTREAM_NM = path.join(UPSTREAM_SRC, 'node_modules');
const PNPM_DIR = path.join(UPSTREAM_NM, '.pnpm');

// ── 3. 上游 workspace 包 ────────────────────────────────────────────────────
const rootPkgPath = path.join(UPSTREAM_SRC, 'package.json');
if (!fs.existsSync(rootPkgPath)) die(`上游根 package.json 不存在：${rootPkgPath}`);
const rootPkg = JSON.parse(fs.readFileSync(rootPkgPath, 'utf8'));
const workspaceGlobs = Array.isArray(rootPkg.workspaces) ? (rootPkg.workspaces.packages || rootPkg.workspaces) : null;
if (!workspaceGlobs || workspaceGlobs.length === 0) die('上游根 package.json 没有 workspaces（不是 pnpm 工作区）');
const workspacePackages = [];
for (const glob of workspaceGlobs) {
  const scoped = /^.+\/@\*\/\*$/.test(glob);
  if (scoped) {
    const base = glob.replace(/@\*\/\*$/, '');
    const baseDir = path.join(UPSTREAM_SRC, base);
    if (!fs.existsSync(baseDir)) continue;
    for (const entry of fs.readdirSync(baseDir, { withFileTypes: true })) {
      if (!entry.isDirectory() || entry.name.startsWith('.')) continue;
      // scoped glob（packages/@*/*）：@ 开头的条目是 scope 组目录，其直接子目录才是包；
      // 其余条目（packages/* 形式混入时）自身即包。
      const candidates = entry.name.startsWith('@')
        ? fs.readdirSync(path.join(baseDir, entry.name), { withFileTypes: true })
            .filter((e) => e.isDirectory() && !e.name.startsWith('.'))
            .map((e) => path.join(baseDir, entry.name, e.name))
        : [path.join(baseDir, entry.name)];
      for (const dir of candidates) {
        const pkgPath = path.join(dir, 'package.json');
        if (!fs.existsSync(pkgPath)) continue;
        const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'));
        if (pkg.name && pkg.name !== FRONTEND_ANCHOR) workspacePackages.push({ name: pkg.name, version: String(pkg.version || ''), dir });
      }
    }
    continue;
  }
  // 通用段数处理：剥掉尾部 /* 段得到扫描根；通配符只有一个且结尾是 /* 则其直接
  // 子目录即包（vendor/*、apps/*），否则再下一层（packages/*/* → packages/<组>/<包>）；
  // 完全无通配（website）则扫描根本身即包。
  const segments = glob.split('/');
  while (segments.length > 0 && segments[segments.length - 1] === '*') segments.pop();
  if (segments.length === 0) continue;
  const scanRoot = path.join(UPSTREAM_SRC, ...segments);
  if (!fs.existsSync(scanRoot)) continue;
  const starCount = (glob.match(/\*/g) || []).length;
  if (starCount === 0) {
    const pkgPath = path.join(scanRoot, 'package.json');
    if (fs.existsSync(pkgPath)) {
      const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'));
      if (pkg.name && pkg.name !== FRONTEND_ANCHOR) workspacePackages.push({ name: pkg.name, version: String(pkg.version || ''), dir: scanRoot });
    }
    continue;
  }
  const oneLevel = glob.endsWith('/*') && starCount === 1;
  const dirs = oneLevel
    ? [scanRoot]
    : fs.readdirSync(scanRoot, { withFileTypes: true }).filter((e) => e.isDirectory() && !e.name.startsWith('.')).map((e) => path.join(scanRoot, e.name));
  for (const dir of dirs) {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      if (!entry.isDirectory() || entry.name.startsWith('.')) continue;
      const pkgPath = path.join(dir, entry.name, 'package.json');
      if (!fs.existsSync(pkgPath)) continue;
      const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'));
      if (pkg.name && pkg.name !== FRONTEND_ANCHOR) workspacePackages.push({ name: pkg.name, version: String(pkg.version || ''), dir: path.join(dir, entry.name) });
    }
  }
}
if (workspacePackages.length === 0) die('没有解析到任何 workspace 包');

// ── 4. pnpm 虚拟仓库索引 ────────────────────────────────────────────────────
if (!fs.existsSync(PNPM_DIR)) die(`找不到 ${PNPM_DIR}（上游未用 pnpm 安装？）`);
const pnpmIndex = new Map(); // key name@version -> { key, pkgDir, realPkgDir }
const pnpmByRealPath = new Map(); // realpath -> key
for (const entry of fs.readdirSync(PNPM_DIR, { withFileTypes: true })) {
  if (!entry.isDirectory()) continue;
  // pnpm 虚拟目录名：<name（scope 用 + 编码）>@<version>[_<peer 后缀>]。name 段不含 '@'，
  // 故分隔符是 scope 之后的第一个 '@'（不能取 lastIndexOf——version/peer 后缀里也有 '@'）。
  const m = /^((?:@[^@+]+\+[^@+]+)|[^@+]+)@([^_]*)(_.*)?$/.exec(entry.name);
  if (!m) continue; // 无版本段的 peer 虚拟目录，跳过（其真实包另有目录）
  const pkgName = m[1].replace(/\+/g, '/');
  const pkgDir = path.join(PNPM_DIR, entry.name, 'node_modules', ...pkgName.split('/'));
  const pkgJsonPath = path.join(pkgDir, 'package.json');
  if (!fs.existsSync(pkgJsonPath)) continue;
  try {
    const pkg = JSON.parse(fs.readFileSync(pkgJsonPath, 'utf8'));
    if (pkg.name !== pkgName) continue;
    const key = `${pkg.name}@${String(pkg.version || '')}`;
    const realPkgDir = fs.realpathSync(pkgDir);
    pnpmIndex.set(key, { key, pkgDir, realPkgDir });
    pnpmByRealPath.set(realPkgDir, key);
  } catch {
    // 损坏的 package.json 跳过（安装完整性由 ledger 负责）
  }
}

// 上游根 node_modules 的顶层条目（workspace 链接 + 提升包）
const rootIndex = new Map(); // name -> { kind: 'workspace'|'pnpm', key, realDir }
for (const entry of fs.readdirSync(UPSTREAM_NM, { withFileTypes: true })) {
  if (!entry.isDirectory() || entry.name.startsWith('.')) continue;
  const realDir = fs.realpathSync(path.join(UPSTREAM_NM, entry.name));
  const pkgJsonPath = path.join(realDir, 'package.json');
  if (!fs.existsSync(pkgJsonPath)) continue;
  let pkg;
  try {
    pkg = JSON.parse(fs.readFileSync(pkgJsonPath, 'utf8'));
  } catch {
    continue;
  }
  if (!pkg.name) continue;
  const underWorkspace = realDir === UPSTREAM_SRC || isUnder(realDir, UPSTREAM_SRC, workspaceGlobs);
  if (underWorkspace) {
    const ws = workspacePackages.find((w) => w.dir === realDir);
    if (ws) rootIndex.set(pkg.name, { kind: 'workspace', key: `${ws.name}@${ws.version}`, realDir });
  } else {
    const key = `${pkg.name}@${String(pkg.version || '')}`;
    if (pnpmIndex.has(key) && pnpmIndex.get(key).realPkgDir === realDir) {
      rootIndex.set(pkg.name, { kind: 'pnpm', key, realDir });
    }
  }
}

function isUnder(dir, root, globs) {
  const rel = path.relative(root, dir);
  if (rel === '') return true;
  if (rel.startsWith('..')) return false;
  for (const glob of globs) {
    const base = glob.includes('/') ? glob.replace(/\*.*$/, '') : glob;
    if (rel === base || rel.startsWith(base + path.sep)) return true;
  }
  return false;
}

// ── 5. 依赖解析 + BFS 闭包拷贝 ───────────────────────────────────────────────
// 平台专属二进制剪枝清单（t14，用户 m00948 拍板瘦身）：引擎跑在 Android arm64 上，
// 下列包是桌面平台原生二进制/helper，npm registry 无 android 变体，永远加载不了，
// 属纯死重量。保留纯 JS 壳（libreoffice-kit 本体、sherpa-onnx wrapper、dsh-cua 核心），
// 让运行时要用到时以 unavailable/MODULE_NOT_FOUND 优雅失败，而不是启动即崩。
// 匹配规则按包名（@scope/name 或 name）；剪掉的包不参与闭包遍历，其依赖随之不装。
const PRUNE_PLATFORM_PACKAGES = [
  // LibreOffice 原生引擎各平台子包（win32-x64 / darwin-* / linux-*-glibc / wasm …）：
  // 桌面文档转换的 ~200 MB manylinux/原生构建，Android 上不可执行；纯 JS 壳保留。
  { match: (n) => /^@deepseek-ai\/libreoffice-kit-(win32|darwin|linux|wasm)/.test(n),
    why: 'LibreOffice 原生引擎平台子包（桌面平台，registry 无 android 变体，Android 不可执行）' },
  // sherpa-onnx 离线语音各平台子包（win-x64 / linux-x64 / darwin-* …）：原生模型+二进制。
  { match: (n) => /^sherpa-onnx-(win|linux|darwin|macos|wasm)/.test(n),
    why: 'sherpa-onnx 离线语音平台子包（桌面平台原生二进制，registry 无 android 变体）' },
  // dsh-cua 桌面平台后端（computer-use）：保留 @deepseek-ai/dsh-cua 核心壳。
  { match: (n) => /^@deepseek-ai\/dsh-cua-(windows|darwin|linux)/.test(n),
    why: 'dsh-cua 桌面平台后端（computer-use 平台实现；保留核心壳）' },
  // win32/linux 桌面专属原生 helper：Android 上不可执行，纯 JS 路径不依赖它们启动。
  { match: (n) => /^(?:@deepseek-ai\/(?:dsh-win32-process|dsh-sandbox-windows-acl|dsh-pwsh-local|dsh-util-bwrap)|node-addon-require-builtin-win32-x64-msvc)$/.test(n),
    why: 'win32/linux 桌面专属原生 helper（Android 上不可执行，启动不依赖）' },
];
function prunePlatformPackage(name) {
  for (const rule of PRUNE_PLATFORM_PACKAGES) {
    if (rule.match(name)) return rule;
  }
  return null;
}

/** 递归统计目录原始字节数（剪枝留痕用；目录不存在/不可读时返回 0）。 */
function walkSize(dir) {
  let total = 0;
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) total += walkSize(full);
    else if (entry.isFile()) total += fs.statSync(full).size;
  }
  return total;
}

function resolveDepName(depName, fromWorkspace, fromPnpmPdir) {
  if (depName === FRONTEND_ANCHOR) return null; // 锚点包不进入装配闭包
  // 1) pnpm 隔离布局：.pnpm/<pdir>/node_modules/<dep>
  if (fromPnpmPdir) {
    const candidate = path.join(PNPM_DIR, fromPnpmPdir, 'node_modules', depName);
    if (fs.existsSync(candidate)) {
      const real = fs.realpathSync(candidate);
      if (pnpmByRealPath.has(real)) return pnpmByRealPath.get(real);
      const ws = workspacePackages.find((w) => w.dir === real);
      if (ws) return `${ws.name}@${ws.version}`;
    }
  }
  // 2) 根 node_modules（提升 / workspace 链接）
  const root = path.join(UPSTREAM_NM, depName);
  if (fs.existsSync(root)) {
    const real = fs.realpathSync(root);
    const ws = workspacePackages.find((w) => w.dir === real);
    if (ws) return `${ws.name}@${ws.version}`;
    if (pnpmByRealPath.has(real)) return pnpmByRealPath.get(real);
  }
  // 3) 索引兜底（同名任意版本）
  for (const [key, item] of pnpmIndex) {
    if (key.startsWith(`${depName}@`)) return key;
  }
  return null;
}

const visited = new Map(); // key -> { name, version, fromWorkspace, pnpmPdir }
const queue = [];
const collisions = [];
const prunedPlatformPackages = []; // t14 剪枝记录：{ name, why, key, rawBytes }
const prunedNames = new Set();
for (const ws of workspacePackages) {
  const key = `${ws.name}@${ws.version}`;
  if (!visited.has(key)) {
    visited.set(key, { name: ws.name, version: ws.version, fromWorkspace: true, dir: ws.dir });
    queue.push(key);
  }
}
const DEP_KEYS = ['dependencies', 'peerDependencies', 'optionalDependencies'];
while (queue.length > 0) {
  const key = queue.shift();
  const item = visited.get(key);
  const pkgPath = item.fromWorkspace ? path.join(item.dir, 'package.json') : path.join(pnpmIndex.get(key).pkgDir, 'package.json');
  const pkg = JSON.parse(fs.readFileSync(pkgPath, 'utf8'));
  for (const depKey of DEP_KEYS) {
    for (const [depName, depRange] of Object.entries(pkg[depKey] || {})) {
      const resolved = resolveDepName(depName, item.fromWorkspace, item.fromWorkspace ? null : item.pnpmPdir);
      if (!resolved) continue;
      // t14 平台剪枝：命中清单的包不进入闭包（不拷、不遍历其依赖），记录留痕。
      const rule = prunePlatformPackage(depName);
      if (rule) {
        if (!prunedNames.has(depName)) {
          prunedNames.add(depName);
          const entry = pnpmIndex.get(resolved);
          let rawBytes = 0;
          if (entry) {
            try {
              rawBytes = walkSize(entry.pkgDir);
            } catch {
              rawBytes = 0;
            }
          }
          prunedPlatformPackages.push({ name: depName, why: rule.why, key: resolved, rawBytes });
        }
        continue;
      }
      if (!visited.has(resolved)) {
        const entry = pnpmIndex.get(resolved);
        visited.set(resolved, {
          name: resolved.slice(0, resolved.lastIndexOf('@')),
          version: resolved.slice(resolved.lastIndexOf('@') + 1),
          fromWorkspace: false,
          pnpmPdir: entry ? path.basename(path.dirname(path.dirname(entry.pkgDir))) : null,
        });
        queue.push(resolved);
      } else {
        // 扁平树同名不同版冲突：depName 解析到 resolved，但同名的另一个版本已先拷贝
        const resolvedName = resolved.slice(0, resolved.lastIndexOf('@'));
        for (const [otherKey, other] of visited) {
          if (other.name === resolvedName && otherKey !== resolved) {
            collisions.push({ name: depName, range: String(depRange), resolved, kept: otherKey });
            break;
          }
        }
      }
    }
  }
}

// 拷贝：workspace 包整目录（去 node_modules）；.pnpm 包只拷贝包体目录。
// 两种来源都剪掉包内嵌套 node_modules/.bin shim（引擎载荷不允许可执行 shim）。
// 手写递归拷贝而不是 fs.cpSync：上游 workspace 树的 node_modules 里是 pnpm 的符号链接/
//联接（指向 .pnpm store），cpSync 在 Windows 上会尝试重建链接而报
// ERROR_PRIVILEGE_NOT_HELD（1314）；且引擎载荷本就不允许任何链接，遇到直接跳过。
const copiedPackages = [];
function copyDir(src, dest) {
  fs.mkdirSync(dest, { recursive: true });
  for (const entry of fs.readdirSync(src, { withFileTypes: true })) {
    const s = path.join(src, entry.name);
    const d = path.join(dest, entry.name);
    let st;
    try {
      st = fs.lstatSync(s);
    } catch {
      continue;
    }
    if (st.isSymbolicLink()) continue; // 符号链接/联接：载荷不允许，跳过（扁平树另有本体）
    if (st.isDirectory()) copyDir(s, d);
    else if (st.isFile()) fs.copyFileSync(s, d);
  }
}
function stripNestedBin(dest) {
  const binDir = path.join(dest, 'node_modules', '.bin');
  if (fs.existsSync(binDir)) fs.rmSync(binDir, { recursive: true, force: true });
}
for (const [key, item] of visited) {
  // t14 剪枝兜底：闭包遍历已拦截，此处再拦一次（防御性，正常不会命中）。
  if (prunedNames.has(item.name)) continue;
  const dest = path.join(OUT_DIR, 'node_modules', item.name);
  if (item.fromWorkspace) {
    const ws = workspacePackages.find((w) => `${w.name}@${w.version}` === key);
    copyDir(ws.dir, dest);
    if (fs.existsSync(path.join(dest, 'node_modules'))) fs.rmSync(path.join(dest, 'node_modules'), { recursive: true, force: true });
  } else {
    const entry = pnpmIndex.get(key);
    copyDir(entry.pkgDir, dest);
    stripNestedBin(dest);
  }
  stripNestedBin(dest);
  copiedPackages.push(key);
}

// ── 6. 注入本项目 JS 插件与移动端 bundle（必须在补丁之前：补丁 14 等直接改我们的插件源码） ──
const injectedPlugins = [];
const PLUGIN_DIRS = ['plugin-device', 'android-shell', 'plugin-auto-approval', 'llm-service-lite'];
for (const dirName of PLUGIN_DIRS) {
  const src = path.join(PLUGINS_ROOT, 'js', 'packages', dirName);
  if (!fs.existsSync(src)) continue;
  const pkg = JSON.parse(fs.readFileSync(path.join(src, 'package.json'), 'utf8'));
  if (!pkg.name) die(`插件 ${dirName} 的 package.json 缺少 name`);
  copyDir(src, path.join(OUT_DIR, 'node_modules', pkg.name));
  stripNestedBin(path.join(OUT_DIR, 'node_modules', pkg.name));
  injectedPlugins.push(`${pkg.name}@${String(pkg.version || '')}`);
}
const mobileBundleSrc = path.join(PLUGINS_ROOT, 'files', 'bundles', 'dsh-mobile');
if (fs.existsSync(mobileBundleSrc)) {
  copyDir(mobileBundleSrc, path.join(OUT_DIR, 'node_modules', '@deepseek-ai', 'dsh-mobile'));
  stripNestedBin(path.join(OUT_DIR, 'node_modules', '@deepseek-ai', 'dsh-mobile'));
}

// ── 7. 构建期补丁（ledger keep=true，按文件名顺序） ─────────────────────────
const ledgerConfig = JSON.parse(fs.readFileSync(LEDGER_CONFIG, 'utf8'));
const patchList = (ledgerConfig.patches || [])
  .filter((p) => p.keep === true)
  .sort((a, b) => String(a.file).localeCompare(String(b.file)))
  .map((p) => p.file);
const patchResults = [];
for (const file of patchList) {
  const patchPath = path.join(PATCHES_DIR, file);
  if (!fs.existsSync(patchPath)) die(`补丁文件不存在：${patchPath}`);
  const patchExe = findPatchExe();
  // -p1：补丁路径形如 a/node_modules/...，剥掉 a/ 后相对 OUT_DIR 解析（GNU patch 默认 strip 不可依赖）；
  // --forward：重复装配时“已应用过”的补丁静默跳过，避免同一棵树二次装配硬失败。
  const r = spawnSync(patchExe.exe, patchExe.args.concat(['-p1', '--forward', '-i', patchPath]), {
    cwd: OUT_DIR,
    encoding: 'utf8',
    windowsHide: true,
  });
  const combined = `${r.stdout || ''}${r.stderr || ''}`.trim();
  if (r.status !== 0) {
    patchResults.push({ file, code: r.status, output: combined });
    die(`补丁 ${file} 应用失败（exit ${r.status}）：\n${combined}`);
  }
  patchResults.push({ file, code: 0, output: combined });
}

function findPatchExe() {
  const candidates = process.platform === 'win32'
    ? [['patch', []], [path.join('C:\\Program Files\\Git\\usr\\bin\\patch.exe'), []]]
    : [['patch', []], ['/usr/bin/patch', []]];
  for (const [exe, extra] of candidates) {
    const r = spawnSync(exe, ['--version'], { encoding: 'utf8', windowsHide: true });
    if (r.status === 0) return { exe, args: extra };
  }
  return { exe: 'patch', args: [] };
}

// ── 7. 内联 {}.DSH_CLIENT_VERSION（与 android/build.ps1 t81 同口径） ─────────
const clientVersionLiteral = `"${DSH_VERSION}"`;
const clientRoot = path.join(OUT_DIR, 'node_modules', '@deepseek-ai');
let inlineReplacements = 0;
let inlineAlready = 0;
if (fs.existsSync(clientRoot)) {
  for (const entry of walkRegularFiles(clientRoot)) {
    if (path.basename(entry) !== 'client.js') continue;
    const text = fs.readFileSync(entry, 'utf8');
    if (text.includes('{}.DSH_CLIENT_VERSION')) {
      fs.writeFileSync(entry, text.replaceAll('{}.DSH_CLIENT_VERSION', clientVersionLiteral), { encoding: 'utf8' });
      inlineReplacements += 1;
    } else if (text.includes(clientVersionLiteral)) {
      inlineAlready += 1;
    }
  }
}

// ── 8. 剪枝：.bin 与符号链接 ────────────────────────────────────────────────
const binDir = path.join(OUT_DIR, 'node_modules', '.bin');
if (fs.existsSync(binDir)) fs.rmSync(binDir, { recursive: true, force: true });
let symlinkCount = 0;
function walkRegularFiles(root) {
  const out = [];
  const stack = [root];
  while (stack.length > 0) {
    const current = stack.pop();
    let entries;
    try {
      entries = fs.readdirSync(current, { withFileTypes: true });
    } catch {
      continue;
    }
    for (const entry of entries) {
      const full = path.join(current, entry.name);
      let real;
      try {
        real = fs.lstatSync(full);
      } catch {
        continue;
      }
      if (real.isSymbolicLink()) {
        symlinkCount += 1;
        die(`引擎树含符号链接（装配阶段必须全部剪除）：${path.relative(OUT_DIR, full)}`);
      }
      if (real.isDirectory()) stack.push(full);
      else if (real.isFile()) out.push(full);
    }
  }
  return out;
}

// ── 10. 全树扫描（最终树；完成符号链接自检与文件计数） ────────────────────────
const treeFiles = walkRegularFiles(path.join(OUT_DIR, 'node_modules'));

// ── 10. 断言：不得存在前端锚点（锚点由 engine-pack 注入） ─────────────────────
const anchorDir = path.join(OUT_DIR, 'node_modules', '@deepseek-ai', 'dsh-web-frontend');
// 先前的部分装配可能留下锚点目录：装配口径是“绝不预置”，直接清除后断言。
if (fs.existsSync(anchorDir)) fs.rmSync(anchorDir, { recursive: true, force: true });
if (fs.existsSync(anchorDir)) die('引擎树已存在 @deepseek-ai/dsh-web-frontend 锚点（装配阶段不得预置，由 engine-pack 注入）');

// ── 11. 根 package.json ─────────────────────────────────────────────────────
const rootPackageJson = JSON.stringify({
  name: '@dsh-android/engine',
  version: ENGINE_VERSION,
  private: true,
  description: 'DSHA Android engine bundle（扁平 npm 树，内容口径见 PRD §7.1）',
  dependencies: { '@deepseek-ai/dsh': DSH_VERSION },
}, null, 2);
fs.writeFileSync(path.join(OUT_DIR, 'package.json'), rootPackageJson + '\n', 'utf8');

// ── 12. 结构与一致性自检 ────────────────────────────────────────────────────
const checks = {};
function check(name, ok, detail = '') {
  checks[name] = { ok, detail };
  if (!ok) die(`自检失败：${name}${detail ? `（${detail}）` : ''}`);
}
const dshPkgPath = path.join(OUT_DIR, 'node_modules', '@deepseek-ai', 'dsh', 'package.json');
check('dsh-package-version', fs.existsSync(dshPkgPath) && JSON.parse(fs.readFileSync(dshPkgPath, 'utf8')).version === DSH_VERSION,
  fs.existsSync(dshPkgPath) ? JSON.parse(fs.readFileSync(dshPkgPath, 'utf8')).version : 'missing');
check('web-app-lib', fs.existsSync(path.join(OUT_DIR, 'node_modules', '@deepseek-ai', 'dsh-web-app', 'lib')));
check('scope-dir', fs.existsSync(path.join(OUT_DIR, 'node_modules', '@deepseek-ai')));
check('no-bin', !fs.existsSync(path.join(OUT_DIR, 'node_modules', '.bin')));
check('no-symlinks', symlinkCount === 0, `${symlinkCount} 个符号链接`);
check('no-frontend-anchor', !fs.existsSync(anchorDir));
check('plugins-injected', injectedPlugins.length === PLUGIN_DIRS.length, injectedPlugins.join(', '));
check('mobile-bundle', fs.existsSync(path.join(OUT_DIR, 'node_modules', '@deepseek-ai', 'dsh-mobile', 'package.json')));
check('root-package-dependency', JSON.parse(fs.readFileSync(path.join(OUT_DIR, 'package.json'), 'utf8')).dependencies['@deepseek-ai/dsh'] === DSH_VERSION);
check('files-count', treeFiles.length > 0, `${treeFiles.length} 个常规文件`);

// ── 13. 报告 ────────────────────────────────────────────────────────────────
const report = {
  schemaVersion: 1,
  kind: 'engine-tree-assembly',
  ok: true,
  upstreamCommit,
  dshVersion: DSH_VERSION,
  engineVersion: ENGINE_VERSION,
  installNote,
  workspacePackages: workspacePackages.length,
  copiedPackages: copiedPackages.length,
  collisions,
  prunedPlatformPackages: prunedPlatformPackages.map((p) => ({
    name: p.name,
    version: p.key ? p.key.slice(p.key.lastIndexOf('@') + 1) : null,
    rawBytes: p.rawBytes,
    why: p.why,
  })),
  patches: patchResults,
  inline: { replaced: inlineReplacements, alreadyInlined: inlineAlready },
  injectedPlugins,
  checks,
  fileCount: treeFiles.length,
};
fs.mkdirSync(path.dirname(REPORT_PATH), { recursive: true });
fs.writeFileSync(REPORT_PATH, `${JSON.stringify(report, null, 2) + '\n'}`, 'utf8');

process.stdout.write(`[assemble-engine-tree] PASS · 引擎树 ${OUT_DIR}\n` +
  `  上游提交   ${upstreamCommit}\n` +
  `  dsh 版本   ${DSH_VERSION} · 引擎版本 ${ENGINE_VERSION}\n` +
  `  workspace 包 ${workspacePackages.length} · 拷贝包 ${copiedPackages.length} · 常规文件 ${treeFiles.length}\n` +
  `  平台剪枝   ${prunedPlatformPackages.length} 个平台专属二进制包（不进闭包）：` +
  `${prunedPlatformPackages.map((p) => `${p.name}（${(p.rawBytes / 1048576).toFixed(1)}MB 原始）`).join(', ')}\n` +
  `  补丁       ${patchResults.length} 个全部应用\n` +
  `  内联       替换 ${inlineReplacements} 个 client.js（已内联 ${inlineAlready}）\n` +
  `  插件       ${injectedPlugins.join(', ')}\n` +
  `  报告       ${REPORT_PATH}\n`);
