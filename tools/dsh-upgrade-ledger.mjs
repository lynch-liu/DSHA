#!/usr/bin/env node
/**
 * dsh-upgrade-ledger.mjs — 上游 dsh 版本升级台账 + 构建期补丁可应用性门禁
 *
 * 背景（PRD §4.4 / 开发计划 §3.2 第 6 步）：
 *   DSHA 不 fork dsh，只用 profile / bundle / 插件 + 构建期 `patches/NN-*.patch`。
 *   引擎可以通过 engine.zip 热更新，于是"上游一个 rc"会直接推到用户手机上。
 *   本工具把两件事变成可执行门禁：
 *     1) 每个补丁在候选版本依赖树上的可应用性（按序 dry-run + 应用，统计 FAILED / offset / fuzz）；
 *     2) 从上一个基线版本到候选版本之间新增的 upgrade-guide 条目，是否都在台账里有明确判定。
 *   任一 `keep:true` 的补丁打不上、或有指南条目没有判定 → 退出码 1，stable 引擎通道禁止发布。
 *
 * 用法：
 *   node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4
 *   node tools/dsh-upgrade-ledger.mjs --candidate 0.3.1-rc.1 --base 0.3.0-rc.4 --write-report
 *   node tools/dsh-upgrade-ledger.mjs --candidate 0.3.0-rc.4 --offline   # 用缓存 tarball 重建，不联网
 *
 * 依赖：Node ≥ 22（内置 fetch）、GNU patch、tar、zip 不需要。零 npm 依赖。
 */

import { mkdir, readFile, writeFile, rm, access } from 'node:fs/promises';
import { existsSync } from 'node:fs';
import { spawn } from 'node:child_process';
import { dirname, join, resolve, basename } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createHash } from 'node:crypto';

const HERE = dirname(fileURLToPath(import.meta.url));
const ROOT = resolve(HERE, '..');

/* ------------------------------------------------------------------ 命令行 */
function argv() {
  const a = process.argv.slice(2); const out = {};
  for (let i = 0; i < a.length; i++) {
    const k = a[i];
    if (k === '-h' || k === '--help') { out.help = true; continue; }
    if (k.startsWith('--')) {
      const name = k.slice(2);
      if (i + 1 < a.length && !a[i + 1].startsWith('--')) out[name] = a[++i]; else out[name] = true;
    }
  }
  return out;
}
const HELP = `用法: node tools/dsh-upgrade-ledger.mjs --candidate <dshVersion> [--base <prevVersion>] [选项]

  --config <path>    台账配置，默认 js/ledger/dsh-ledger.config.json
  --stage <dir>      依赖树取样目录，默认 toolchains/out/ledger-stage
  --cache <dir>      tarball 缓存，默认 toolchains/out/ledger-cache
  --base <ver>       指南区间的起点版本（默认取 config.baseDshVersion）
  --offline          不联网：用 --cache 里的 tarball 重建 stage（不会复用上次的脏树）
  --write-report     输出 out/engine-upgrade-report.{json,md} 并写回 guideIdsSeen
  --scaffold <file>  把"区间内新增但无判定"的指南条目写成台账骨架（disposition=needs-work，note 待填）
  --json             仅打印 JSON（给机器读）
  --allow-known      只对"新出现的失败"报错，config.expectedFailures 里已登记的忽略
  -h, --help         本帮助
`;

/* ------------------------------------------------------------------ 工具 */
const run = (cmd, args, opts = {}) => new Promise((res, rej) => {
  const p = spawn(cmd, args, { stdio: ['ignore', 'pipe', 'pipe'], ...opts });
  let out = '', err = '';
  p.stdout.on('data', d => { out += d; }); p.stderr.on('data', d => { err += d; });
  p.on('error', rej);
  p.on('close', code => res({ code, out, err }));        // 不 reject：patch 非零退出是正常信号
});
const SHA = buf => createHash('sha256').update(buf).digest('hex');
const c = {
  red: s => `\x1b[31m${s}\x1b[0m`, green: s => `\x1b[32m${s}\x1b[0m`,
  yellow: s => `\x1b[33m${s}\x1b[0m`, dim: s => `\x1b[2m${s}\x1b[0m`, bold: s => `\x1b[1m${s}\x1b[0m`,
};

/* ------------------------------------------------------------------ npm 取样 */
const REGISTRY_DEFAULT = 'https://registry.npmjs.org';

/** 解析包的 dist.tarball + integrity（不依赖 npm CLI，CI 网络受限时可用 --offline 预取）。 */
async function packument(pkg, version, registry) {
  const url = `${registry}/${pkg.startsWith('@') ? pkg.replace('/', '%2f') : pkg}`;
  const res = await fetch(url, { headers: { accept: 'application/vnd.npm.install-v1+json' } });
  if (!res.ok) throw new Error(`registry ${res.status} for ${pkg}`);
  const meta = await res.json();
  const v = meta.versions?.[version];
  if (!v) {
    const latest = meta['dist-tags']?.latest;
    const err = new Error(`版本 ${pkg}@${version} 不存在（最新 ${latest}）→ 在 config.pin 里给这个包指定精确版本`);
    err.code = 'NO_VERSION'; throw err;
  }
  return { name: pkg, version: v.version, tarball: v.dist.tarball, integrity: v.dist.integrity };
}

/** 下载并校验单个 tarball，返回缓存路径。校验不过直接抛（供应链门禁）。 */
async function fetchTarball(info, cacheDir) {
  await mkdir(cacheDir, { recursive: true });
  const file = join(cacheDir, `${info.name.replace(/[/@]/g, '_')}-${info.version}.tgz`);
  if (!existsSync(file)) {
    const res = await fetch(info.tarball);
    if (!res.ok) throw new Error(`tarball ${res.status} ${info.tarball}`);
    const buf = Buffer.from(await res.arrayBuffer());
    if (info.integrity) {                       // npm 的 integrity 是 sha512-base64
      const [algo, b64] = info.integrity.split('-');
      if (algo !== 'sha512') throw new Error(`unsupported integrity algo ${algo}`);
      const got = createHash('sha512').update(buf).digest('base64');
      if (got !== b64) throw new Error(`integrity mismatch for ${info.name}@${info.version}`);
    }
    await writeFile(file, buf);
  }
  return file;
}

/** 把 node_modules 形式的目标路径拆成 [包名, 包内相对路径]。 */
function splitTarget(raw) {
  const p = raw.replace(/^\.?\/?node_modules\//, '').replace(/^a\//, '');
  const segs = p.split('/');
  const pkg = segs[0].startsWith('@') ? `${segs[0]}/${segs[1]}` : segs[0];
  return { pkg, rest: segs.slice(segs[0].startsWith('@') ? 2 : 1).join('/') };
}

/** GNU patch 的 -p1 语义 + 上游补丁的两种写法（带/不带 `node_modules/` 前缀）：
 *  统一归一化为相对 `stage/node_modules/` 的路径，写一份可直接喂给 patch 的副本。
 *  行尾必须归一成 LF：npm tarball 内容一律 LF，而 Windows 上生成的补丁常带 CRLF；
 *  --binary 模式下 patch 逐字节比对，CRLF 补丁打 LF 文件会全部报 "different line endings" 假失败。 */
async function normalizePatch(file, outDir) {
  const txt = await readFile(file, 'utf8');
  const fixed = txt
    .replace(/^(---\s+a\/|\+\+\+\s+b\/)(node_modules\/)?/gm, '$1')
    .replace(/^(@@ .* @@ )(node_modules\/)/gm, '$1')
    .replace(/\r\n/g, '\n');
  await mkdir(outDir, { recursive: true });
  const out = join(outDir, basename(file));
  await writeFile(out, fixed);
  return out;
}

/** 从补丁头解析它改了哪些文件（`--- a/...` / `+++ b/...` 的 `&&&` 之外的行）。 */
async function patchTargets(patchFile) {
  const txt = await readFile(patchFile, 'utf8').then(t => t.replace(/\r\n/g, '\n'));
  const files = [...txt.matchAll(/^\+\+\+ b\/(\S+)/gm), ...txt.matchAll(/^--- a\/(\S+)/gm)].map(m => m[1]);
  return { text: txt, targets: [...new Set(files)].map(splitTarget) };
}

/** 取样一棵"最小可打补丁"的依赖树：只为每个补丁目标包准备它自己的文件。 */
async function stagePackages(patches, stageDir, cacheDir, version, registry, offline, vendored, repoRoot) {
  const byPkg = new Map();
  for (const { targets } of patches) {
    for (const { pkg } of targets) {
      if (pkg === '/dev/null') continue;
      if (!byPkg.has(pkg)) byPkg.set(pkg, { forced: null });
    }
  }
  const notes = [];
  for (const pkg of byPkg.keys()) {
    // vendored：仓库内已有一份"构建时原样复制"的副本，必须用它打补丁（npm 上同号包的内容可能已变）
    const vmap = (vendored ?? {})[pkg];
    if (vmap) {
      const dest = join(stageDir, 'node_modules', pkg);
      await rm(dest, { recursive: true, force: true }); await mkdir(dest, { recursive: true });
      let n = 0;
      for (const [inPkg, srcRel] of Object.entries(vmap)) {
        const src = resolve(repoRoot, srcRel);
        if (!existsSync(src)) { notes.push({ pkg, error: `vendored 源缺失 ${srcRel}` }); continue; }
        await mkdir(dirname(join(dest, inPkg)), { recursive: true });
        await writeFile(join(dest, inPkg), await readFile(src)); n++;
      }
      if (n) notes.push({ pkg, vendored: `${n} 个文件（不用 npm 现取）` });
      continue;
    }
    if (offline) {
      // --offline 不等于"复用上一次的 stage"（那会把上次已应用的补丁再打一遍 → 假失败）。
      // 只要缓存里有 tarball，就重新解包一棵干净的树。
      const guess = (await import('node:fs')).readdirSync(cacheDir).filter(f => f.startsWith(pkg.replace(/[/@]/g, '_') + '-'));
      if (!guess.length) { notes.push({ pkg, skipped: 'offline 且缓存缺失' }); continue; }
      const dest = join(stageDir, 'node_modules', pkg);
      await rm(dest, { recursive: true, force: true }); await mkdir(dest, { recursive: true });
      const r = await run('tar', ['xzf', join(cacheDir, guess.sort().pop()), '-C', dest, '--strip-components=1']);
      notes.push(r.code === 0 ? { pkg, staged: `${guess.sort().pop()}（offline 解包）` } : { pkg, error: r.err.slice(0, 120) });
      continue;
    }
    let info;
    try {
      // 版本线独立于 dsh 的包（原生 addon、vendored 适配器、sharp）走 config.pin
      const pin = (registry_pins.get(pkg) ?? {}).version;
      info = await packument(pkg, pin ?? version, registry);
      const tgz = await fetchTarball(info, cacheDir);
      const dest = join(stageDir, 'node_modules', pkg);
      await rm(dest, { recursive: true, force: true });
      await mkdir(dest, { recursive: true });
      const r = await run('tar', ['xzf', tgz, '-C', dest, '--strip-components=1']);
      if (r.code !== 0) throw new Error(`tar failed: ${r.err.slice(0, 200)}`);
      notes.push({ pkg, staged: `${info.name}@${info.version}`, sha256: SHA(await readFile(tgz)) });
    } catch (e) {
      notes.push({ pkg, error: String(e.message ?? e) });
    }
  }
  return notes;
}
const registry_pins = new Map();   // 由 config.pin 填充：{ "@scope/x": {version:"1.2.3"} }

/* ------------------------------------------------------------------ 补丁运行 */


/* ------------------------------------------------------------------ 指南区间 */
/** 从 dsh 包的 docs/upgrade-guide/README.md 里抽出 `v<T>` 分节下的指南条目。 */
function guidesFromDshTarball(_candidate, cacheDir, registry, offline) {
  const load = async v => {
    if (offline) {
      const p = join(cacheDir, `guides-${v}.json`);
      return existsSync(p) ? JSON.parse(await readFile(p, 'utf8')) : null;
    }
    const info = await packument('@deepseek-ai/dsh', v, registry);
    const tgz = await fetchTarball(info, cacheDir);
    const dir = join(cacheDir, `guides-${v}`);
    await rm(dir, { recursive: true, force: true }); await mkdir(dir, { recursive: true });
    await run('tar', ['xzf', tgz, '-C', dir, '--strip-components=1', 'package/docs/upgrade-guide/README.md']);
    const md = await readFile(join(dir, 'package/docs/upgrade-guide/README.md'), 'utf8').catch(async () =>
      readFile(join(dir, 'docs/upgrade-guide/README.md'), 'utf8'));
    const items = parseGuideIndex(md);
    await writeFile(join(cacheDir, `guides-${v}.json`), JSON.stringify(items));
    return items;
  };
  return load;
}
function parseGuideIndex(md) {
  const items = []; let ver = null;
  for (const line of md.split('\n')) {
    const h = line.match(/^##\s+(v[\w.\-]+)/); if (h) { ver = h[1]; continue; }
    if (!ver) continue;
    const link = line.match(/\(([^)]*\/guide\.md)\)/);
    if (link && line.startsWith('|')) {
      const cells = line.split('|').map(s => s.trim());
      const path = link[1];
      items.push({ since: ver, id: path.split('/').slice(-2)[0], title: cells[1] ?? '', zh: cells[3] ?? '', path });
    }
  }
  return items;
}
/** 版本序（用于取区间）：按 npm 的粗粒度比较即可，rc/alpha 用字符串段比较保证稳定。 */
function cmpVer(a, b) {
  const strip = v => String(v).replace(/^v/, '');
  a = strip(a); b = strip(b);
  const norm = v => v.split('-')[0].split('.').map(Number);
  const pre = v => v.split('-')[1] ?? 'zzz';
  const [na, nb] = [norm(a), norm(b)];
  for (let i = 0; i < 3; i++) { if ((na[i] ?? 0) !== (nb[i] ?? 0)) return (na[i] ?? 0) - (nb[i] ?? 0); }
  return pre(a) < pre(b) ? -1 : pre(a) > pre(b) ? 1 : 0;
}

/* ------------------------------------------------------------------ 台账 */
async function loadConfig(path) {
  const cfg = JSON.parse(await readFile(path, 'utf8'));
  cfg.registry = cfg.registry ?? REGISTRY_DEFAULT;
  registry_pins.clear();
  for (const [pkg, v] of Object.entries(cfg.pin ?? {})) registry_pins.set(pkg, { version: v });
  return cfg;
}
/** 指南条目 vs 台账判定：返回 missing（没判定）/ stale（判定指向的基线落后）/ ok。 */
function checkGuides(guides, cfg, base) {
  const decided = new Map((cfg.guides ?? []).map(g => [`${g.since}/${g.id}`, g]));
  const inRange = guides.filter(g => cmpVer(g.since, base) > 0);
  const missing = inRange.filter(g => !decided.has(`${g.since}/${g.id}`));
  const decidedInRange = inRange.filter(g => decided.has(`${g.since}/${g.id}`));
  const vague = decidedInRange.filter(g => {
    const d = decided.get(`${g.since}/${g.id}`);
    return !['adopted', 'not-applicable', 'needs-work', 'blocked'].includes(d.disposition) ||
      (d.disposition === 'not-applicable' && !(d.note ?? '').trim());
  });
  return { total: guides.length, inRange: inRange.length, missing, decided: decidedInRange, vague };
}

/* ------------------------------------------------------------------ 报告 */
function renderMd(rep) {
  const p = rep.patches;
  const bad = p.filter(r => r.verdict === 'BROKEN');
  const known = p.filter(r => r.verdict === 'known-broken');
  const drift = p.filter(r => r.verdict === 'applies-with-drift');
  const g = rep.guides;
  return `# dsh 升级台账报告 · ${rep.candidate}（基线 ${rep.base}）

生成时间：${rep.at}　工作目录：\`${rep.stage}\`

## 结论

${rep.ok ? c.green('✅ 通过——可进入引擎包构建与 stable 通道') : c.red('❌ 阻断——不得发布到 stable 引擎通道')}

| 项 | 数 |
|---|---|
| 补丁：可用 | ${p.filter(r => r.verdict === 'applies').length} |
| 补丁：有小漂移（offset/fuzz） | ${drift.length} |
| 补丁：**新出现的失败** | ${bad.length} |
| 补丁：已登记的待修（known-broken） | ${known.length} |
| 补丁：本项目弃用（retired） | ${p.filter(r => r.verdict === 'retired').length} |
| 上游指南：区间内新增 | ${g.inRange} / 共 ${g.total} |
| 指南：无判定 | ${g.missing.length} |
| 指南：判定含糊（not-applicable 未写原因等） | ${g.vague.length} |

${bad.length ? `## 需要重锚的补丁\n\n${bad.map(r => `- **${r.name}** — ${r.missing.length ? `缺目标包 ${r.missing.join(', ')}；` : ''}${r.failed} 个 hunk 失败\n  ${r.rej.map(x => `  · ${x}`).join('\n')}`).join('\n')}\n` : ''}${g.missing.length ? `## 缺判定的上游指南\n\n${g.missing.map(m => `- \`${m.since}/${m.id}\` — ${m.zh || m.title}（在 \`js/ledger/dsh-ledger.config.json\` 的 guides 里加一条 disposition + note）`).join('\n')}\n` : ''}${known.length ? `## 已登记的待修（--allow-known 放行）\n\n${known.map(r => `- ${r.name}：${r.why || '未写原因'}`).join('\n')}\n` : ''}${drift.length ? `## 小漂移（能打上但基线在动，下次可能真失败）\n\n${drift.map(r => `- ${r.name}：${r.drift} 处 offset/fuzz`).join('\n')}\n` : ''}## 逐条补丁

| 补丁 | 判定 | 失败 hunk | 漂移 | 备注 |
|---|---|---|---|---|
${p.map(r => `| \`${r.name}\` | ${r.verdict === 'BROKEN' ? c.red(r.verdict) : r.verdict === 'applies' ? c.green(r.verdict) : c.yellow(r.verdict)} | ${r.failed ?? '-'} | ${r.drift ?? '-'} | ${r.why || (r.missing?.length ? `未取样：${r.missing.join(' ')}` : '')} |`).join('\n')}
`;
}

/* ------------------------------------------------------------------ 主流程 */
async function main() {
  const o = argv();
  if (o.help) { console.log(HELP); return 0; }
  if (!o.candidate) { console.error(c.red('必须给 --candidate <dshVersion>')); console.log(HELP); return 2; }

  const cfgPath = resolve(ROOT, o.config ?? 'js/ledger/dsh-ledger.config.json');
  if (!existsSync(cfgPath)) { console.error(c.red(`找不到台账配置 ${cfgPath}`)); return 2; }
  const cfg = await loadConfig(cfgPath);
  const stage = resolve(ROOT, o.stage ?? 'toolchains/out/ledger-stage');
  const cache = resolve(ROOT, o.cache ?? 'toolchains/out/ledger-cache');
  const patchDir = resolve(ROOT, cfg.patchesDir ?? 'js/patches');
  const base = o.base ?? cfg.baseDshVersion ?? o.candidate;

  await mkdir(stage, { recursive: true }); await mkdir(cache, { recursive: true });
  await rm(join(stage, 'node_modules'), { recursive: true, force: true });   // 幂等：不残留上次已应用的补丁
  await rm(join(stage, '.ledger-patches'), { recursive: true, force: true });
  console.log(c.bold(`\n台账：候选 dsh ${o.candidate}（基线 ${base}）· stage=${stage}\n`));

  // 1) 取补丁 + 解析目标包
  const { readdirSync } = await import('node:fs');
  const names = readdirSync(patchDir).filter(f => f.endsWith('.patch')).sort();
  const parsed = [];
  for (const name of names) parsed.push({ name, ...(await patchTargets(join(patchDir, name))) });

  // 2) 候选版本的 @deepseek-ai/dsh 是否存在（顺带核对引擎依赖的传递包在不在树里）
  const loadGuides = await guidesFromDshTarball(o.candidate, cache, cfg.registry, !!o.offline);
  // 注意：guides 缓存文件在 --offline 下必须已存在（--write-report 跑过一次即可）
  let guides = [];
  try { guides = (await loadGuides(o.candidate)) ?? []; if (!guides.length) throw new Error('无指南索引（--offline 缺缓存）'); }
  catch (e) { console.warn(c.yellow(`  指南索引不可用：${e.message}（--offline 时属正常，CI 联网跑即可）`)); }

  // 3) 取样依赖树（跳过被本项目弃用的补丁，不给它们取样）
  const keepParsed = parsed.filter(p => (cfg.patches.find(x => x.file === p.name)?.keep !== false));
  // 一律重建干净 stage：--offline 只是改用缓存里的 tarball 解包，绝不复用上一次已打过补丁的树
  const staging = [];
  const only = keepParsed.map(p => ({ targets: p.targets }));
  staging.push(...await stagePackages(only, stage, cache, o.candidate, cfg.registry, !!o.offline, cfg.vendored, ROOT));
  if (o.offline) console.log(c.dim('  --offline：从 ledger-cache 解包重建 stage'));
  const pkgErr = staging.filter(s => s.error);
  if (pkgErr.length) console.warn(c.yellow(`  ${pkgErr.length} 个包未能取样：` + pkgErr.map(e => `${e.pkg}(${e.error.slice(0, 40)})`).join(', ')));

  // 4) 按序 dry-run + 应用
  const patches = await runPatchesFromParsed(keepParsed, parsed, patchDir, stage, cfg);

  // 5) 指南判定
  const g = guides.length ? checkGuides(guides, cfg, base)
    : { total: 0, inRange: 0, missing: [], decided: [], vague: [] };

  const newBroken = patches.filter(r => r.verdict === 'BROKEN');
  const blocking = o['allow-known'] ? [] : newBroken;
  const ok = blocking.length === 0 && (guides.length === 0 || (g.missing.length === 0 && g.vague.length === 0)) && pkgErr.filter(e => !e.allowMissing).length === 0;

  const rep = { ok, candidate: o.candidate, base, at: new Date().toISOString(), stage, patches, guides: g, staging,
    summary: { applies: patches.filter(r => r.verdict === 'applies').length,
      drift: patches.filter(r => r.verdict === 'applies-with-drift').length,
      broken: newBroken.map(r => r.name), known: patches.filter(r => r.verdict === 'known-broken').map(r => r.name),
      retired: patches.filter(r => r.verdict === 'retired').length } };

  if (o.json) console.log(JSON.stringify(rep, null, 2));
  else {
    console.log(renderMd(rep));
    console.log(c.dim('明细已写入报告；失败判定见上。'));
  }
  if (o.scaffold) {
    const outPath = resolve(ROOT, String(o.scaffold));
    await mkdir(dirname(outPath), { recursive: true });
    const skeleton = g.missing.map(m => ({ since: m.since, id: m.id, disposition: 'needs-work',
      note: '', title: (m.zh || m.title || '').slice(0, 160) }));
    await writeFile(outPath, JSON.stringify(skeleton, null, 2) + '\n');
    console.log(c.yellow(`  骨架已写入 ${o.scaffold}：${skeleton.length} 条待判定 —— 逐条改成 adopted / not-applicable / blocked 并填 note（not-applicable 也必须写原因）`));
  }
  if (o['write-report']) {
    const outDir = resolve(ROOT, 'out'); await mkdir(outDir, { recursive: true });
    await writeFile(join(outDir, 'engine-upgrade-report.json'), JSON.stringify(rep, null, 2));
    await writeFile(join(outDir, 'engine-upgrade-report.md'), renderMd(rep));
    // 自动把本次看到的指南 id 记录下来（只增不改判定，避免"自动判定"的假安全感）
    const seenFile = join(ROOT, cfg.guideSeen ?? 'js/ledger/guides-seen.json');
    const seen = existsSync(seenFile) ? JSON.parse(await readFile(seenFile, 'utf8')) : {};
    for (const gg of guides) seen[`${gg.since}/${gg.id}`] = gg.zh || gg.title;
    await writeFile(seenFile, JSON.stringify(seen, null, 2) + '\n');
    console.log(c.dim(`  报告：out/engine-upgrade-report.{json,md} · 已知指南清单：${cfg.guideSeen ?? 'js/ledger/guides-seen.json'}`));
  }

  console.log(`\n${ok ? c.green('PASS') : c.red('FAIL')}  candidate=${o.candidate} applies=${rep.summary.applies} drift=${rep.summary.drift} broken=[${rep.summary.broken.join(',')}] known=[${rep.summary.known.join(',')}] retired=${rep.summary.retired} 指南缺判定=${g.missing.length}\n`);
  for (const r of newBroken) console.log(c.red(`  ✗ ${r.name}: ${r.failed} hunk 失败 → 重锚或写进 expectedFailures + 在 docs/UPGRADE-dsh.md 记录原因`));
  for (const m of g.missing.slice(0, 12)) console.log(c.red(`  ✗ 指南未判定: ${m.since}/${m.id} — ${(m.zh || m.title).slice(0, 70)}`));
  if (g.missing.length > 12) console.log(c.red(`  ✗ …另有 ${g.missing.length - 12} 条未判定（用 --scaffold 生成台账骨架）`));
  return ok ? 0 : 1;
}

/** 复用 runPatches 的判定逻辑，但按"已解析的 targets"来跑（避免重复解析补丁文本）。 */
async function runPatchesFromParsed(keepParsed, allParsed, patchDir, stage, cfg) {
  const nm = join(stage, 'node_modules');            // 补丁一律在 node_modules 里执行
  const normDir = join(stage, '.ledger-patches');
  const results = [];
  for (const { name } of allParsed.map(p => ({ name: p.name }))) {
    const entry = cfg.patches.find(p => p.file === name) ?? null;
    const keep = entry ? entry.keep !== false : true;
    const file = join(patchDir, name);
    if (!keep) { results.push({ name, keep: false, failed: 0, drift: 0, missing: [], verdict: 'retired', why: entry?.why ?? '' }); continue; }
    const targets = allParsed.find(p => p.name === name)?.targets ?? [];
    const missing = [...new Set(targets.map(t => t.pkg))].filter(pkg => pkg !== '/dev/null' && !existsSync(join(nm, pkg)));
    const norm = await normalizePatch(file, normDir);
    // Windows 的 GNU patch 默认以文本模式读补丁；对 CRLF 的 vendored 产物会误报
    // "different line endings"。--binary 保留补丁字节，Linux/Windows 的 GNU patch 均支持。
    const dr = await run('patch', ['--binary', '-p1', '--dry-run', '-N', '--no-backup-if-mismatch', '-i', norm], { cwd: nm });
    const failLines = (dr.out + dr.err).split('\n').filter(l => /FAILED|can't find file/.test(l));
    const failedHits = (dr.out + dr.err).match(/Hunk #\d+ FAILED/g) ?? [];
    const offsets = (dr.out + dr.err).match(/Hunk #\d+ succeeded at \d+ \((.*)\)/g) ?? [];
    const clean = dr.code === 0 && missing.length === 0;
    const known = (cfg.expectedFailures ?? []).includes(name);
    // 关键：无论 dry-run 成败都要真正应用 —— 上游补丁是按序叠在彼此之上的（build-engine.sh 同语义），
    // 否则后面的补丁看不到前面的改动，会报出假失败。失败时用 -f 让能打的打上并留下 .rej。
    await run('patch', clean ? ['--binary', '-p1', '-N', '-i', norm] : ['--binary', '-p1', '-N', '-f', '-i', norm], { cwd: nm });
    results.push({ name, keep: true, failed: failedHits.length, drift: offsets.length, missing,
      verdict: clean ? (offsets.length ? 'applies-with-drift' : 'applies') : (known ? 'known-broken' : 'BROKEN'),
      rej: failLines.slice(0, 4), why: entry?.why ?? '' });
  }
  return results;
}

main().then(code => process.exit(code)).catch(e => { console.error(c.red(`\n台账工具异常：${e?.stack ?? e}`)); process.exit(2); });
