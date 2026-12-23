#!/usr/bin/env node
// T102-PREP · dist 发布载荷：筛选、规范清单、摘要与自检（零第三方依赖，Node >= 22）。
// 规范来源：engine/dist-payload-plan.md 定稿 v1.0 §2.3、§3.5、§5.2、§5.3。
//
// 这个模块同时被 build-dsh-web-dist（CLI: filter / verify）与 engine-pack.mjs 使用，
// 保证 CI 产出与引擎侧复核是同一份实现、同一套摘要口径。

import { createHash } from 'node:crypto'
import {
  appendFileSync, copyFileSync, existsSync, lstatSync, mkdirSync, readFileSync,
  readdirSync, rmSync, writeFileSync,
} from 'node:fs'
import { dirname, join, parse, resolve } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'

export const ALGORITHM = 'sha256'
export const DIST_ARTIFACT_PREFIX = 'web-dist-'
// 仅用于本机干跑：S-1a 是在 9e7a0955 之上的 dirty 工作树里构建的，绝不能冒充干净上游 commit。
export const REFERENCE_COMMIT_PATTERN = /^s1a-worktree-dirty-[0-9a-f]{8,40}$/
export const HEX40_PATTERN = /^[0-9a-f]{40}$/
export const HEX64_PATTERN = /^[0-9a-f]{64}$/

export function sha256Hex(data) {
  return createHash('sha256').update(data).digest('hex')
}

/** UTF-8 字节序比较（不是 localeCompare，不受运行环境 locale 影响）。 */
export function utf8Compare(a, b) {
  return Buffer.compare(Buffer.from(a, 'utf8'), Buffer.from(b, 'utf8'))
}

export function sortPaths(paths) {
  return [...paths].sort(utf8Compare)
}

/** 相对 dist/ 的路径是否属于排除面（§2.3：全部 *.map、preview.html、preview/）。 */
export function isExcludedDistPath(rel) {
  return rel.endsWith('.map') || rel === 'preview.html' || rel.startsWith('preview/')
}

export function isSafeRelPath(rel) {
  if (typeof rel !== 'string' || rel.length === 0) return false
  if (rel.includes('\\') || rel.includes('\0') || rel.startsWith('/')) return false
  return rel.split('/').every((seg) => seg !== '' && seg !== '.' && seg !== '..')
}

/**
 * 递归枚举 root 下全部普通文件，返回相对 POSIX 路径（已排序）。
 * 遇到符号链接或任何非普通文件立即失败：扁平 npm 树与发布载荷都不允许符号链接。
 */
export function walkRegularFiles(root, label = root) {
  if (!existsSync(root)) throw new Error(`${label}: 目录不存在 ${root}`)
  const rootStat = lstatSync(root)
  if (rootStat.isSymbolicLink()) throw new Error(`${label}: 根目录是符号链接（拒绝）：${root}`)
  if (!rootStat.isDirectory()) throw new Error(`${label}: 不是目录：${root}`)
  const out = []
  const visit = (absDir, relDir) => {
    const names = readdirSync(absDir).sort(utf8Compare)
    for (const name of names) {
      const abs = join(absDir, name)
      const rel = relDir ? `${relDir}/${name}` : name
      const st = lstatSync(abs)
      if (st.isSymbolicLink()) throw new Error(`${label}: 拒绝符号链接 ${rel}`)
      if (st.isDirectory()) {
        visit(abs, rel)
      } else if (st.isFile()) {
        out.push(rel)
      } else {
        throw new Error(`${label}: 拒绝非普通文件 ${rel}（mode=${st.mode.toString(8)}）`)
      }
    }
  }
  visit(root, '')
  return sortPaths(out)
}

export function hashRegularFile(absPath) {
  const buf = readFileSync(absPath)
  return { bytes: buf.length, sha256: sha256Hex(buf) }
}

/** 对 root 下的给定相对路径逐一计算 {path, bytes, sha256}，保持传入顺序计算后按 UTF-8 排序。 */
export function describeFiles(root, relPaths, label = root) {
  return sortPaths(relPaths).map((rel) => {
    const abs = join(root, ...rel.split('/'))
    const st = lstatSync(abs)
    if (!st.isFile() || st.isSymbolicLink()) throw new Error(`${label}: 不是普通文件 ${rel}`)
    return { path: rel, bytes: st.size, sha256: hashRegularFile(abs).sha256 }
  })
}

/** §5.3 规范清单行：`<sha256>  <bytes>  dist/<相对路径>\n`，按 `dist/...` UTF-8 字节序升序。 */
export function canonicalDistListing(files) {
  const sorted = [...files].sort((a, b) => utf8Compare(`dist/${a.path}`, `dist/${b.path}`))
  return sorted.map((f) => `${f.sha256}  ${f.bytes}  dist/${f.path}\n`).join('')
}

export function distPayloadDigest(files) {
  return sha256Hex(Buffer.from(canonicalDistListing(files), 'utf8'))
}

export function distArtifactName(dshVersion, digest) {
  return `${DIST_ARTIFACT_PREFIX}${dshVersion}-${digest.slice(0, 8)}`
}

export function serializeDistManifest(manifest) {
  return `${JSON.stringify(manifest, null, 2)}\n`
}

/** 从 index.html 的 src=/href= 提取全部 `./…` 本地引用，返回相对 dist/ 的路径。 */
export function indexLocalReferences(html) {
  const refs = []
  const re = /\b(?:src|href)\s*=\s*["'](\.\/[^"']+)["']/g
  for (const m of html.matchAll(re)) {
    let raw = m[1].split('#')[0].split('?')[0]
    try {
      raw = decodeURIComponent(raw)
    } catch {
      throw new Error(`index.html 中本地引用无法解码：${m[1]}`)
    }
    if (raw === './' || raw === '.') continue
    if (!raw.startsWith('./')) throw new Error(`index.html 本地引用不是 ./ 相对路径：${m[1]}`)
    const rel = raw.slice(2)
    if (!isSafeRelPath(rel)) throw new Error(`index.html 本地引用越界或非法：${m[1]}`)
    refs.push(rel)
  }
  return [...new Set(refs)]
}

function checkVersionField(value, label) {
  if (typeof value !== 'string' || !/^[0-9A-Za-z][0-9A-Za-z.+_-]*$/.test(value)) {
    throw new Error(`${label}: 版本号非法或缺失：${JSON.stringify(value)}`)
  }
}

function checkCommitField(commit, allowReferenceCommit) {
  if (HEX40_PATTERN.test(commit)) return
  if (allowReferenceCommit && REFERENCE_COMMIT_PATTERN.test(commit)) return
  throw new Error(
    `dist-manifest.upstreamCommit 必须是 40 位小写 hex（干净上游 commit）；` +
    `实际为 ${JSON.stringify(commit)}。本地干跑参考值请显式使用 --allow-reference-dist。`,
  )
}

/**
 * 独立复核一个 dist bundle（安装布局：root/dist/** + root/dist-manifest.json）。
 * 重算规范清单与摘要，核对版本、artifact 名、文件集合、逐文件字节/哈希、排除面与 index.html 引用。
 */
export function verifyDistBundle({
  distDir, manifestPath, expectedDshVersion, expectedDigest, expectedArtifactName,
  expectedUpstreamCommit, allowReferenceCommit = false, label = 'dist',
}) {
  if (!existsSync(distDir)) throw new Error(`${label}: 缺少 dist 目录 ${distDir}`)
  if (!existsSync(manifestPath)) throw new Error(`${label}: 缺少 dist-manifest.json ${manifestPath}`)
  let manifest
  try {
    manifest = JSON.parse(readFileSync(manifestPath, 'utf8'))
  } catch (e) {
    throw new Error(`${label}: dist-manifest.json 不是合法 JSON：${e.message}`)
  }
  if (manifest === null || typeof manifest !== 'object' || Array.isArray(manifest)) {
    throw new Error(`${label}: dist-manifest.json 顶层必须是对象`)
  }
  const allowedKeys = new Set(['dshVersion', 'upstreamCommit', 'algorithm', 'digest', 'files'])
  const extraKeys = Object.keys(manifest).filter((k) => !allowedKeys.has(k))
  if (extraKeys.length) throw new Error(`${label}: dist-manifest.json 含未约定字段 ${extraKeys.join(', ')}`)
  checkVersionField(manifest.dshVersion, `${label}: dshVersion`)
  if (manifest.algorithm !== ALGORITHM) throw new Error(`${label}: algorithm 必须是 "${ALGORITHM}"`)
  if (typeof manifest.upstreamCommit !== 'string') throw new Error(`${label}: upstreamCommit 缺失`)
  checkCommitField(manifest.upstreamCommit, allowReferenceCommit)
  if (typeof manifest.digest !== 'string' || !HEX64_PATTERN.test(manifest.digest)) {
    throw new Error(`${label}: digest 必须是 64 位小写 hex`)
  }
  if (!Array.isArray(manifest.files) || manifest.files.length === 0) {
    throw new Error(`${label}: files[] 不能为空`)
  }
  const seen = new Set()
  let prev = null
  for (const entry of manifest.files) {
    if (entry === null || typeof entry !== 'object' || Array.isArray(entry)) {
      throw new Error(`${label}: files[] 条目必须是对象`)
    }
    const keys = Object.keys(entry)
    if (keys.length !== 3 || !keys.includes('path') || !keys.includes('bytes') || !keys.includes('sha256')) {
      throw new Error(`${label}: files[] 条目字段必须恰为 path/bytes/sha256：${JSON.stringify(entry)}`)
    }
    if (!isSafeRelPath(entry.path)) throw new Error(`${label}: files[].path 非法：${JSON.stringify(entry.path)}`)
    if (isExcludedDistPath(entry.path)) throw new Error(`${label}: 清单含应排除文件 ${entry.path}`)
    if (!Number.isSafeInteger(entry.bytes) || entry.bytes < 0) throw new Error(`${label}: ${entry.path} bytes 非法`)
    if (typeof entry.sha256 !== 'string' || !HEX64_PATTERN.test(entry.sha256)) {
      throw new Error(`${label}: ${entry.path} sha256 必须是 64 位小写 hex`)
    }
    if (seen.has(entry.path)) throw new Error(`${label}: files[] 路径重复 ${entry.path}`)
    seen.add(entry.path)
    if (prev !== null && utf8Compare(`dist/${prev}`, `dist/${entry.path}`) >= 0) {
      throw new Error(`${label}: files[] 未按 UTF-8 字节序严格升序（${prev} 之后是 ${entry.path}）`)
    }
    prev = entry.path
  }

  if (expectedDshVersion !== undefined && manifest.dshVersion !== expectedDshVersion) {
    throw new Error(`${label}: dist dshVersion=${manifest.dshVersion} 与期望 ${expectedDshVersion} 不符`)
  }
  if (expectedUpstreamCommit !== undefined && manifest.upstreamCommit !== expectedUpstreamCommit) {
    throw new Error(`${label}: dist upstreamCommit=${manifest.upstreamCommit} 与锁定 ${expectedUpstreamCommit} 不符`)
  }

  const recomputedFromManifest = distPayloadDigest(manifest.files)
  if (recomputedFromManifest !== manifest.digest) {
    throw new Error(
      `${label}: 清单自洽失败：按 files[] 重算 digest=${recomputedFromManifest}，清单记录 ${manifest.digest}`,
    )
  }
  if (expectedDigest !== undefined && manifest.digest !== expectedDigest) {
    throw new Error(`${label}: 重算 digest=${manifest.digest} 与上游 job output ${expectedDigest} 不符`)
  }
  const artifactName = distArtifactName(manifest.dshVersion, manifest.digest)
  if (expectedArtifactName !== undefined && artifactName !== expectedArtifactName) {
    throw new Error(`${label}: 计算 artifact-name=${artifactName} 与期望 ${expectedArtifactName} 不符`)
  }

  const actualPaths = walkRegularFiles(distDir, `${label}/dist`)
  const badPresent = actualPaths.filter(isExcludedDistPath)
  if (badPresent.length) throw new Error(`${label}: dist/ 内混入应排除文件：${badPresent.join(', ')}`)
  const listed = manifest.files.map((f) => f.path)
  const missing = listed.filter((p) => !actualPaths.includes(p))
  const extra = actualPaths.filter((p) => !seen.has(p))
  if (missing.length || extra.length) {
    throw new Error(
      `${label}: dist/ 实际文件集合与清单不符：缺少 [${missing.join(', ')}]；多出 [${extra.join(', ')}]`,
    )
  }
  const actualFiles = []
  let totalBytes = 0
  for (const entry of manifest.files) {
    const abs = join(distDir, ...entry.path.split('/'))
    const st = lstatSync(abs)
    if (st.size !== entry.bytes) {
      throw new Error(`${label}: ${entry.path} 实际 ${st.size} B ≠ 清单 ${entry.bytes} B`)
    }
    const sha = hashRegularFile(abs).sha256
    if (sha !== entry.sha256) {
      throw new Error(`${label}: ${entry.path} 实际 sha256=${sha} ≠ 清单 ${entry.sha256}`)
    }
    totalBytes += entry.bytes
    actualFiles.push({ path: entry.path, bytes: entry.bytes, sha256: entry.sha256 })
  }
  const actualDigest = distPayloadDigest(actualFiles)
  if (actualDigest !== manifest.digest) {
    throw new Error(`${label}: 按实际文件重算 digest=${actualDigest} ≠ 清单 ${manifest.digest}`)
  }

  const indexPath = join(distDir, 'index.html')
  if (!existsSync(indexPath)) throw new Error(`${label}: dist/index.html 不存在`)
  const refs = indexLocalReferences(readFileSync(indexPath, 'utf8'))
  if (refs.length === 0) throw new Error(`${label}: index.html 未解析到任何 ./ 本地引用（解析器失效或页面异常）`)
  const missingRefs = refs.filter((r) => !actualPaths.includes(r))
  if (missingRefs.length) throw new Error(`${label}: index.html 引用的本地资源缺失：${missingRefs.join(', ')}`)

  return {
    manifest,
    manifestText: serializeDistManifest(manifest),
    manifestSha256: sha256Hex(readFileSync(manifestPath)),
    digest: manifest.digest,
    sha8: manifest.digest.slice(0, 8),
    artifactName,
    files: actualFiles,
    fileCount: actualFiles.length,
    totalBytes,
    indexRefs: refs,
  }
}

export function assertNotDangerousOutDir(outDir, label = 'out') {
  const abs = resolve(outDir)
  if (abs === parse(abs).root) throw new Error(`${label}: 拒绝把文件系统根目录当作输出目录`)
  return abs
}

/** §5.2 ④⑤⑥：按发布规则筛选、复制到 <out>/dist、生成 dist-manifest.json，并对写出结果再复核一次。 */
export function filterDistToPayload({
  srcDir, outDir, dshVersion, upstreamCommit, allowReferenceCommit = false,
  expectedUpstreamCommit, label = 'filter',
}) {
  checkVersionField(dshVersion, `${label}: --dsh-version`)
  if (typeof upstreamCommit !== 'string') throw new Error(`${label}: 必须给 --upstream-commit`)
  checkCommitField(upstreamCommit, allowReferenceCommit)
  if (!existsSync(srcDir)) throw new Error(`${label}: 源 dist 目录不存在 ${srcDir}`)
  const outAbs = assertNotDangerousOutDir(outDir, `${label}: --out`)
  if (outAbs === resolve(srcDir)) throw new Error(`${label}: --out 不能等于 --src`)

  const all = walkRegularFiles(srcDir, `${label}: 源 dist`)
  const excluded = all.filter(isExcludedDistPath)
  const included = all.filter((p) => !isExcludedDistPath(p))
  if (!included.includes('index.html')) throw new Error(`${label}: 源 dist 缺少 index.html`)
  if (included.length === 0) throw new Error(`${label}: 筛选后发布载荷为空`)

  rmSync(outAbs, { recursive: true, force: true })
  const distOut = join(outAbs, 'dist')
  mkdirSync(distOut, { recursive: true })
  for (const rel of included) {
    const dest = join(distOut, ...rel.split('/'))
    mkdirSync(dirname(dest), { recursive: true })
    copyFileSync(join(srcDir, ...rel.split('/')), dest)
  }
  const copied = walkRegularFiles(distOut, `${label}: 写出 dist`)
  if (copied.length !== included.length || copied.some((p, i) => p !== included[i])) {
    throw new Error(`${label}: 写出后的 dist 文件集合与筛选结果不一致`)
  }
  const files = describeFiles(distOut, copied, `${label}: 写出 dist`)
  const manifest = {
    dshVersion,
    upstreamCommit,
    algorithm: ALGORITHM,
    digest: distPayloadDigest(files),
    files,
  }
  const manifestPath = join(outAbs, 'dist-manifest.json')
  writeFileSync(manifestPath, serializeDistManifest(manifest), 'utf8')

  // ⑥ 重算一次摘要并核对清单自洽（直接复核刚写出的文件，而不是复用内存里的值）。
  const verified = verifyDistBundle({
    distDir: distOut,
    manifestPath,
    expectedDshVersion: dshVersion,
    expectedDigest: manifest.digest,
    expectedArtifactName: distArtifactName(dshVersion, manifest.digest),
    expectedUpstreamCommit: expectedUpstreamCommit ?? upstreamCommit,
    allowReferenceCommit,
    label: `${label}: 写出后复核`,
  })
  return { ...verified, outDir: outAbs, distDir: distOut, manifestPath, excluded, included }
}

export function appendGithubOutputs(file, values) {
  if (!file) return
  const lines = Object.entries(values).map(([k, v]) => `${k}=${v}`).join('\n')
  appendFileSync(file, `${lines}\n`, 'utf8')
}

function parseCli(argv) {
  const out = { _: [] }
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    if (!a.startsWith('--')) { out._.push(a); continue }
    const eq = a.indexOf('=')
    if (eq >= 0) { out[a.slice(2, eq)] = a.slice(eq + 1); continue }
    const key = a.slice(2)
    if (key === 'allow-reference-commit' || key === 'help') { out[key] = true; continue }
    if (i + 1 >= argv.length) throw new Error(`选项 ${a} 缺少值`)
    out[key] = argv[++i]
  }
  return out
}

const HELP = `用法（T102-PREP dist 载荷工具）

  node engine/tools/dist-payload.mjs filter --src <上游 apps/web/dist> --out <输出根>
       --dsh-version <x.y.z> --upstream-commit <40位hex> [--expected-upstream-commit <hex>]
       [--github-output <$GITHUB_OUTPUT>]
       本机 S-1a 参考载荷才加：--allow-reference-commit --upstream-commit s1a-worktree-dirty-9e7a0955

  node engine/tools/dist-payload.mjs verify --bundle <含 dist/ 与 dist-manifest.json 的目录>
       [--dsh-version <期望版本>] [--expect-digest <64hex>] [--expect-artifact-name <名>]
       [--expect-upstream-commit <40hex>] [--allow-reference-commit]

输出布局：<out>/dist/**、<out>/dist-manifest.json；成功时向 stdout 打印摘要，
并（若给 --github-output）追加 artifact-name / dist-digest / dist-sha8。`

function main() {
  const o = parseCli(process.argv.slice(2))
  const cmd = o._[0]
  if (!cmd || o.help) { console.log(HELP); process.exit(cmd ? 0 : 2) }
  if (cmd === 'filter') {
    if (!o.src || !o.out || !o['dsh-version'] || !o['upstream-commit']) {
      throw new Error('filter 需要 --src --out --dsh-version --upstream-commit')
    }
    const r = filterDistToPayload({
      srcDir: resolve(o.src),
      outDir: resolve(o.out),
      dshVersion: o['dsh-version'],
      upstreamCommit: o['upstream-commit'],
      allowReferenceCommit: !!o['allow-reference-commit'],
      expectedUpstreamCommit: o['expected-upstream-commit'],
    })
    appendGithubOutputs(o['github-output'], {
      'artifact-name': r.artifactName,
      'dist-digest': r.digest,
      'dist-sha8': r.sha8,
    })
    console.log(`[dist-payload] 筛选完成：保留 ${r.fileCount} 文件 / ${r.totalBytes} B；排除 ${r.excluded.length} 文件`)
    for (const e of r.excluded) console.log(`  - 排除 ${e}`)
    console.log(`[dist-payload] dshVersion=${r.manifest.dshVersion} upstreamCommit=${r.manifest.upstreamCommit}`)
    console.log(`[dist-payload] dist-sha256=${r.digest}`)
    console.log(`[dist-payload] dist-sha8=${r.sha8} artifact-name=${r.artifactName}`)
    console.log(`[dist-payload] index.html 本地引用 ${r.indexRefs.length}/${r.indexRefs.length} 均存在：${r.indexRefs.join(', ')}`)
    console.log(`[dist-payload] 清单：${r.manifestPath}`)
    return
  }
  if (cmd === 'verify') {
    if (!o.bundle) throw new Error('verify 需要 --bundle <目录>')
    const bundle = resolve(o.bundle)
    const r = verifyDistBundle({
      distDir: join(bundle, 'dist'),
      manifestPath: join(bundle, 'dist-manifest.json'),
      expectedDshVersion: o['dsh-version'],
      expectedDigest: o['expect-digest'],
      expectedArtifactName: o['expect-artifact-name'],
      expectedUpstreamCommit: o['expect-upstream-commit'],
      allowReferenceCommit: !!o['allow-reference-commit'],
    })
    console.log(`[dist-payload] 复核通过：${r.fileCount} 文件 / ${r.totalBytes} B / digest=${r.digest} / sha8=${r.sha8}`)
    console.log(`[dist-payload] artifact-name=${r.artifactName} index 引用=${r.indexRefs.length} 清单自洽且与 dist/ 逐文件一致`)
    return
  }
  throw new Error(`未知子命令 ${cmd}（可用：filter / verify）`)
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    main()
  } catch (e) {
    console.error(`[dist-payload] 错误: ${e.message}`)
    if (process.env.DEBUG) console.error(e.stack)
    process.exit(1)
  }
}
