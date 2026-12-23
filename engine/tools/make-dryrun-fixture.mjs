#!/usr/bin/env node
// T102-PREP · 本机干跑夹具生成器（只用于 macOS/Linux/Windows 开发机试跑，不进发布链路）。
// 生成物全部在 repo/out/engine-dryrun/（gitignored），绝不写入 engine/prebuilts、js/ 或上游源码树。
//
// 夹具由三部分组成：
//   1. 输入原样：repo/out/engine-upgrade-report.json（真实台账报告只读拷贝）与 repo/engine/prebuilts/arm64-v8a（真实 libnode 预编译清单，只读校验）；
//   2. 参考载荷：从 repo/engine/web-dist（S-1a 原始 20 文件参考输出）按定稿 D1 规则筛成 14 文件的干净 dist bundle；
//   3. 合成引擎树：只含少量占位 JS/JSON 的最小 npm 树，用来占出 @deepseek-ai/dsh、dsh-web-app/lib 等锚点解析路径。
//      它不包含任何上游真实实现、不经过 npm/pnpm 安装、不含 .bin、不含补丁/内联步骤产物，因此不能发布、不能上真机。

import { copyFileSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { dirname, join, relative, resolve, sep } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'
import {
  filterDistToPayload, HEX64_PATTERN, sha256Hex, utf8Compare,
} from './dist-payload.mjs'

const HERE = dirname(fileURLToPath(import.meta.url))
const ENGINE_DIR = resolve(HERE, '..')
const REPO_ROOT = resolve(ENGINE_DIR, '..')

const DEFAULT_DSH_VERSION = '0.3.0-rc.4'
const DEFAULT_UPSTREAM_REF = 's1a-worktree-dirty-287aa4e5'
const EXPECTED_REFERENCE_DIGEST = '287aa4e571de298d2e14e14025e1fb4d9df9bee874c61d47edefae2789cbf5c2'
const EXPECTED_REFERENCE_SHA8 = '287aa4e5'

function parseCli(argv) {
  const out = {}
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    if (a === '--help' || a === '-h') { out.help = true; continue }
    if (!a.startsWith('--')) throw new Error(`无法识别的参数：${a}`)
    const eq = a.indexOf('=')
    if (eq >= 0) { out[a.slice(2, eq)] = a.slice(eq + 1); continue }
    if (i + 1 >= argv.length) throw new Error(`选项 ${a} 缺少值`)
    out[a.slice(2)] = argv[++i]
  }
  return out
}

const HELP = `用法：node engine/tools/make-dryrun-fixture.mjs [选项]
  --out <目录>           默认 repo/out/engine-dryrun；必须位于 repo/out/ 之下（脚本会重建该目录）
  --dist-source <目录>   默认 repo/engine/web-dist（S-1a 参考原始输出，只读）
  --dsh-version <版本>   默认 ${DEFAULT_DSH_VERSION}
  --upstream-ref <标签>  默认 ${DEFAULT_UPSTREAM_REF}（仅允许 s1a-worktree-dirty-<hex8..40> 参考标签）
  --help

输出布局：
  <out>/engine-tree/                      合成引擎暂存树（打包时只在此树内注入前端锚点）
  <out>/inputs/web-dist/{dist,dist-manifest.json}
  <out>/inputs/engine-upgrade-report.json
随后执行：
  bash engine/build-engine.sh --dry-run-fixture --allow-reference-dist \\
    --engine-tree <out>/engine-tree --dist-bundle <out>/inputs/web-dist \\
    --ledger-report <out>/inputs/engine-upgrade-report.json \\
    --expected-dsh-version ${DEFAULT_DSH_VERSION} --engine-version 0.0.0-dryrun \\
    --expect-dist-digest ${EXPECTED_REFERENCE_DIGEST} \\
    --expect-artifact-name web-dist-${DEFAULT_DSH_VERSION}-${EXPECTED_REFERENCE_SHA8} \\
    --out <out>/result
注意：--expect-dist-digest/--expect-artifact-name 在干跑中是可选的；建议一并给出以同时演练 job outputs 比对。`

function json(value) {
  return `${JSON.stringify(value, null, 2)}\n`
}

function writeUnder(root, rel, data) {
  const abs = join(root, ...rel.split('/'))
  mkdirSync(dirname(abs), { recursive: true })
  writeFileSync(abs, data)
}

function writeEngineTree(treeRoot, dshVersion) {
  // 根清单：只声明锁定版本；version 0.0.0-dryrun 明确表示非发布件。
  writeUnder(treeRoot, 'package.json', json({
    name: 'dsh-engine-dryrun-fixture',
    version: '0.0.0-dryrun',
    private: true,
    description: 'T102-PREP 合成夹具：不是上游、不可发布、不可用于真机',
    dependencies: { '@deepseek-ai/dsh': dshVersion },
  }))

  const files = new Map()
  files.set('node_modules/@deepseek-ai/dsh/package.json', json({
    name: '@deepseek-ai/dsh',
    version: dshVersion,
    type: 'module',
    description: '合成夹具占位：仅用于版本核对，不含上游实现',
    main: 'lib/index.js',
    bin: { dsh: 'bin/dsh.js' },
  }))
  files.set('node_modules/@deepseek-ai/dsh/bin/dsh.js', [
    '#!/usr/bin/env node',
    "// T102-PREP synthetic fixture placeholder — not the real CLI.",
    "console.log('dsh-engine dry-run fixture placeholder')",
    '',
  ].join('\n'))
  files.set('node_modules/@deepseek-ai/dsh/lib/index.js', [
    '// T102-PREP synthetic fixture placeholder.',
    'export const fixture = true',
    'export const dshVersion = ' + JSON.stringify(dshVersion),
    'export function describe() { return `synthetic @deepseek-ai/dsh ${dshVersion} (not upstream)` }',
    '',
  ].join('\n'))
  files.set('node_modules/@deepseek-ai/dsh/lib/config.js', [
    '// Synthetic config table: compressible repeated text, deterministic, no secrets.',
    'export const fixtureKeys = [',
    ...Array.from({ length: 120 }, (_, i) => `  { key: 'fixture.option.${String(i).padStart(3, '0')}', kind: '${i % 2 ? 'boolean' : 'string'}', default: ${i % 2 ? 'false' : `'placeholder-${i}'`} },`),
    ']',
    '',
  ].join('\n'))

  files.set('node_modules/@deepseek-ai/dsh-web-app/package.json', json({
    name: '@deepseek-ai/dsh-web-app',
    version: dshVersion,
    type: 'module',
    description: '合成夹具占位：提供 dsh-web-app/lib 作为锚点解析起点',
    main: 'lib/index.js',
  }))
  files.set('node_modules/@deepseek-ai/dsh-web-app/lib/index.js', [
    '// T102-PREP synthetic fixture placeholder for the web app host.',
    'import { createRequire } from \'node:module\'',
    'export function resolveDistIndex() {',
    '  const require = createRequire(import.meta.url)',
    '  // Mirrors the upstream strategy: resolve package.json through exports, then join dist/index.html.',
    '  const manifest = require.resolve(\'@deepseek-ai/dsh-web-frontend/package.json\')',
    '  return new URL(\'./dist/index.html\', new URL(\'file://\' + manifest)).pathname',
    '}',
    '',
  ].join('\n'))
  files.set('node_modules/@deepseek-ai/dsh-web-app/lib/placeholder-routes.js', Array.from({ length: 80 }, (_, i) => `export const route${i} = { name: '/fixture/${String(i).padStart(2, '0')}', lazy: false }`).join('\n') + '\n')

  files.set('node_modules/@deepseek-ai/dsh-web-runtime/package.json', json({
    name: '@deepseek-ai/dsh-web-runtime',
    version: dshVersion,
    description: '合成夹具占位',
  }))
  files.set('node_modules/@deepseek-ai/dsh-web-runtime/runtime.cjs', [
    "'use strict'",
    '// Synthetic fixture: repeated pseudo-code to exercise deflate on a larger JS-like file.',
    ...Array.from({ length: 160 }, (_, i) => `function fixtureHandler${String(i).padStart(3, '0')}(request, response) { response.end('fixture-${i}'); }`),
    'module.exports = { fixture: true }',
    '',
  ].join('\n'))

  files.set('node_modules/fixture-only-dep/package.json', json({
    name: 'fixture-only-dep',
    version: '1.2.3',
    type: 'module',
    description: '合成夹具占位依赖（npm 上不存在此测试包）',
    main: 'index.js',
  }))
  files.set('node_modules/fixture-only-dep/index.js', [
    '// T102-PREP synthetic fixture dependency, not a real package.',
    'export const fixtureRows = [',
    ...Array.from({ length: 220 }, (_, i) => `  { id: ${i}, name: 'fixture-entry-${String(i).padStart(3, '0')}', flags: { even: ${i % 2 === 0}, group: '${String.fromCharCode(97 + (i % 5))}' } },`),
    ']',
    '',
  ].join('\n'))
  files.set('node_modules/fixture-only-dep/data/patterns.json', json({
    fixtureOnly: true,
    note: 'synthetic repetitive data; not upstream content',
    rows: Array.from({ length: 200 }, (_, i) => ({
      index: i, pattern: `fixture-pattern-${String(i).padStart(3, '0')}`, repeated: 'alpha-beta-gamma-delta-'.repeat(4),
    })),
  }))
  // 极小文件：deflate 不会更小，用来覆盖 store 分支。
  files.set('node_modules/fixture-only-dep/README.txt', 'fixture\n')
  files.set('node_modules/fixture-only-dep/docs/说明.txt', '这是一个合成夹具文件，用来覆盖非 ASCII 路径的 UTF-8 编码。\n')
  // 非 @deepseek-ai 作用域包，覆盖普通顶层包名的聚合规则。
  files.set('node_modules/another-fixture-pkg/package.json', json({
    name: 'another-fixture-pkg', version: '0.0.7', main: 'main.mjs',
  }))
  files.set('node_modules/another-fixture-pkg/main.mjs', '// Synthetic fixture package.\nexport default function fixture() { return "fixture" }\n')

  for (const rel of [...files.keys()].sort(utf8Compare)) writeUnder(treeRoot, rel, files.get(rel))

  // 返回可核对的合成文件摘要（不进 manifest；仅打印给操作者）。
  return [...files.keys()].sort(utf8Compare).map((rel) => ({ rel, sha: sha256Hex(Buffer.from(files.get(rel), 'utf8')) }))
}

function main() {
  const o = parseCli(process.argv.slice(2))
  if (o.help) { console.log(HELP); return }
  const allowed = new Set(['out', 'dist-source', 'dsh-version', 'upstream-ref'])
  for (const k of Object.keys(o)) if (!allowed.has(k)) throw new Error(`未知选项 --${k}`)

  const dshVersion = o['dsh-version'] ?? DEFAULT_DSH_VERSION
  if (dshVersion !== DEFAULT_DSH_VERSION) {
    throw new Error(`干跑夹具的 dist 参考载荷固定对应 ${DEFAULT_DSH_VERSION}；--dsh-version 仅允许该值`)
  }
  const upstreamRef = o['upstream-ref'] ?? DEFAULT_UPSTREAM_REF
  if (!/^s1a-worktree-dirty-[0-9a-f]{8,40}$/.test(upstreamRef)) {
    throw new Error('干跑夹具只接受 s1a-worktree-dirty-<hex8..40> 参考标签（真实发布必须用干净 40 位 commit）')
  }
  const outAbs = resolve(o.out ?? join(REPO_ROOT, 'out', 'engine-dryrun'))
  const relToOut = relative(join(REPO_ROOT, 'out'), outAbs)
  if (relToOut === '' || relToOut.startsWith('..') || relToOut.startsWith(sep) || relToOut.includes(':')) {
    throw new Error(`--out 必须位于 repo/out/ 之下的独立子目录（避免误删其他产物）：${outAbs}`)
  }
  const distSource = resolve(o['dist-source'] ?? join(ENGINE_DIR, 'web-dist'))
  if (!existsSync(join(distSource, 'index.html'))) throw new Error(`S-1a 参考 dist 源不存在或缺少 index.html：${distSource}`)
  const ledgerSrc = join(REPO_ROOT, 'out', 'engine-upgrade-report.json')
  if (!existsSync(ledgerSrc)) {
    throw new Error(`缺少真实台账报告 ${ledgerSrc}；先运行 node tools/dsh-upgrade-ledger.mjs --candidate ${dshVersion} --base 0.2.2-rc.5 --write-report`)
  }

  rmSync(outAbs, { recursive: true, force: true })
  mkdirSync(outAbs, { recursive: true })
  const treeRoot = join(outAbs, 'engine-tree')
  const distBundle = join(outAbs, 'inputs', 'web-dist')

  const fixtureFiles = writeEngineTree(treeRoot, dshVersion)

  const dist = filterDistToPayload({
    srcDir: distSource,
    outDir: distBundle,
    dshVersion,
    upstreamCommit: upstreamRef,
    allowReferenceCommit: true,
    label: 'S-1a 参考载荷筛选',
  })
  if (dist.digest !== EXPECTED_REFERENCE_DIGEST || dist.sha8 !== EXPECTED_REFERENCE_SHA8) {
    throw new Error(`S-1a 参考载荷摘要漂移：实际 ${dist.digest}，期望 ${EXPECTED_REFERENCE_DIGEST}；请先确认参考输出未被改动`)
  }
  if (!HEX64_PATTERN.test(dist.digest)) throw new Error('dist digest 非 64 位 hex')

  copyFileSync(ledgerSrc, join(outAbs, 'inputs', 'engine-upgrade-report.json'))

  console.log('[dryrun-fixture] 干跑夹具已生成（合成引擎树 + S-1a 参考 dist 筛选件 + 台账报告拷贝）')
  console.log(`[dryrun-fixture] out=${outAbs}`)
  console.log(`[dryrun-fixture] engine-tree=${treeRoot}（${fixtureFiles.length} 个合成文件；不含 @deepseek-ai/dsh-web-frontend，待打包脚本注入）`)
  console.log(`[dryrun-fixture] dist-bundle=${distBundle}（${dist.fileCount} 文件 / ${dist.totalBytes} B / digest=${dist.digest} / sha8=${dist.sha8}）`)
  console.log(`[dryrun-fixture] dist artifact-name=${dist.artifactName} upstreamCommit=${upstreamRef}`)
  console.log(`[dryrun-fixture] ledger-report=${join(outAbs, 'inputs', 'engine-upgrade-report.json')}（自 ${ledgerSrc} 只读拷贝）`)
  console.log('[dryrun-fixture] 下一步：bash engine/build-engine.sh --dry-run-fixture --allow-reference-dist ...（命令模板见 --help）')
  console.log('[dryrun-fixture] 提醒：此夹具为试跑件，releaseEligible=false，不可发布、不可作为真机验收件')
}

try {
  main()
} catch (e) {
  console.error(`[dryrun-fixture] 错误: ${e.message}`)
  process.exit(1)
}

export { writeEngineTree }
