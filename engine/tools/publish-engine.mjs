#!/usr/bin/env node
// T501 · 引擎发布工具：持久归档 / engine-latest.json 生成与 Ed25519 签名 / GitHub Releases 上传。
//
// 依据：PRD §7.3（engine-latest.json format 1）、engine/dist-payload-plan.md §5.4–§5.5、
// release-shell.yml（upload 默认 false、dry-run 先验证再真传、tag 必须已存在、token 不回显）。
//
// 子命令：
//   archive   持久归档 engine.zip + manifest + 摘要 + 体积报告到 out/release/archive/<ver>-<sha16>/；
//             并把 dist 发布载荷打成 web-dist-<dshVersion>-<sha8>.tar.gz 持久归档（保留最近 4 版）。
//   manifest  由 engine-manifest.json 生成 engine-latest.json（PRD §7.3 全字段；sig 留空待 sign 填）。
//   sign      用 Ed25519 私钥对 engine-latest.json 文件字节签名，写回 sig{algo,value,keyId}。
//             ⚠️ 私钥只从环境变量 ENGINE_SIGN_PRIVATE_KEY（base64 PKCS8）或 ENGINE_SIGN_KEY_FILE
//             读取，绝不打印、绝不落盘、绝不进 artifact。缺失即失败（暂停点：私钥托管方式待用户拍板）。
//   upload    GitHub Releases 上传（默认 dry-run 仅出计划；--upload 才真实上传）。
//             资产：engine zip、engine-latest.json、engine.zip.sha256 sidecar、dist 持久归档 tar.gz。
//             通道：stable → prerelease:false；beta → prerelease:true。
//
// 安全口径（沿用 release-shell.ps1）：tag 必须已存在于远端（本工具从不创建 tag）；
// 真实上传要求 repo + token（GITHUB_TOKEN/GH_TOKEN）齐备，缺一即失败，绝不假成功。

import { spawnSync } from 'node:child_process'
import { createHash, createPrivateKey, createPublicKey, sign as edSign, verify as edVerify } from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'

const sha256 = (buf) => createHash('sha256').update(buf).digest('hex')
const sha256File = (p) => sha256(fs.readFileSync(p))

function fail(msg) {
  console.error(`::error title=publish-engine::${msg}`)
  process.exit(1)
}
function info(msg) {
  console.log(msg)
}

function parseArgs(argv) {
  const out = {}
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    if (a.startsWith('--')) {
      const key = a.slice(2)
      if (key === 'upload') out.upload = true
      else out[key] = argv[++i]
    } else {
      fail(`unexpected argument: ${a}`)
    }
  }
  return out
}

function requireOpt(args, name) {
  if (!args[name]) fail(`missing --${name}`)
  return args[name]
}

// ---------------------------------------------------------------- archive
function cmdArchive(args) {
  const engineDir = requireOpt(args, 'engine-dir')
  const distBundle = requireOpt(args, 'dist-bundle')
  const outRoot = requireOpt(args, 'out')
  const keep = Number(args.keep || 4)

  const manifest = JSON.parse(fs.readFileSync(path.join(engineDir, 'engine-manifest.json'), 'utf8'))
  const { engineVersion, engineSha16, dshVersion } = manifest
  const versionDir = `${engineVersion}-${engineSha16}`
  const archiveDir = path.join(outRoot, 'archive', versionDir)
  fs.mkdirSync(archiveDir, { recursive: true })

  // 1) engine.zip 及其证据文件拷贝（zip 逐字节重算摘要与 engine.sha256 复核后才算归档完成）
  const files = ['engine.zip', 'engine-manifest.json', 'engine.sha256', 'engine-size-report.json', 'engine-size-report.md']
  for (const name of files) {
    const src = path.join(engineDir, name)
    if (!fs.existsSync(src)) fail(`engine-dir 缺文件：${name}`)
    const data = fs.readFileSync(src)
    if (name === 'engine.zip') {
      const recorded = fs.readFileSync(path.join(engineDir, 'engine.sha256'), 'utf8').trim().split(/\s+/)[0]
      if (recorded.toLowerCase() !== sha256(data)) fail('engine.zip 与 engine.sha256 记录的摘要不符，归档中止')
    }
    fs.writeFileSync(path.join(archiveDir, name), data)
    info(`archived ${name} (${data.length} bytes, sha256=${sha256(data).slice(0, 12)}…)`)
  }

  // 2) dist 持久归档：tar.gz（dist payload + dist-manifest.json），发布清单要长期重下
  //    dist-bundle 即 web-dist 载荷目录本身（dist-manifest.json 与载荷文件同级）
  const distArchiveDir = path.join(outRoot, 'dist-archive')
  fs.mkdirSync(distArchiveDir, { recursive: true })
  const distManifest = JSON.parse(fs.readFileSync(path.join(distBundle, 'dist-manifest.json'), 'utf8'))
  const sha8 = (distManifest.digest || '').slice(0, 8)
  if (!sha8) fail('dist-manifest.json 缺 digest 字段，无法推导 sha8')
  const distTar = path.join(distArchiveDir, `web-dist-${distManifest.dshVersion}-${sha8}.tar.gz`)
  if (fs.existsSync(distTar)) {
    info(`dist 归档已存在，跳过：${path.basename(distTar)}`)
  } else {
    const staging = path.join(distArchiveDir, `.stage-${sha8}`)
    fs.rmSync(staging, { recursive: true, force: true })
    fs.mkdirSync(path.join(staging, 'dist'), { recursive: true })
    // 载荷目录布局：dist-bundle/{dist-manifest.json, dist/**}（dist/** 即发布载荷）
    const distSrc = path.join(distBundle, 'dist')
    if (!fs.existsSync(distSrc)) fail(`dist-bundle 缺载荷目录：${distSrc}`)
    for (const ent of fs.readdirSync(distSrc, { recursive: true, withFileTypes: true })) {
      if (ent.isFile()) {
        const rel = path.relative(distSrc, path.join(ent.parentPath, ent.name))
        const dest = path.join(staging, 'dist', rel)
        fs.mkdirSync(path.dirname(dest), { recursive: true })
        fs.copyFileSync(path.join(ent.parentPath, ent.name), dest)
      }
    }
    fs.copyFileSync(path.join(distBundle, 'dist-manifest.json'), path.join(staging, 'dist-manifest.json'))
    const r = spawnSync('tar', ['-czf', distTar, '-C', staging, '.'], { stdio: 'inherit' })
    if (r.status !== 0) fail(`tar 打包失败（exit ${r.status}）`)
    fs.rmSync(staging, { recursive: true, force: true })
    info(`dist 归档：${path.basename(distTar)} (${fs.statSync(distTar).size} bytes, sha256=${sha256File(distTar)})`)
  }

  // 3) 保留策略：最近 keep 个引擎版本的 dist 归档，其余删除（plan §5.4）
  const archives = fs.readdirSync(distArchiveDir)
    .filter((n) => /^web-dist-.+\.tar\.gz$/.test(n))
    .sort()
  while (archives.length > keep) {
    const oldest = archives.shift()
    fs.rmSync(path.join(distArchiveDir, oldest))
    info(`retention: 删除旧 dist 归档 ${oldest}（保留最近 ${keep} 版）`)
  }

  const summary = {
    kind: 'engine-archive-summary',
    engineVersion,
    engineSha16,
    dshVersion,
    archiveDir,
    distArchive: path.basename(distTar),
    distArchiveSha256: sha256File(distTar),
    retainedDistArchives: fs.readdirSync(distArchiveDir).filter((n) => /^web-dist-.+\.tar\.gz$/.test(n)).sort(),
  }
  fs.writeFileSync(path.join(archiveDir, 'archive-summary.json'), JSON.stringify(summary, null, 2) + '\n')
  info(`archive PASS → ${archiveDir}`)
}

// ---------------------------------------------------------------- manifest
function cmdManifest(args) {
  const engineDir = requireOpt(args, 'engine-dir')
  const out = requireOpt(args, 'out')
  const tag = requireOpt(args, 'tag')
  const repo = requireOpt(args, 'repo')
  const channel = args.channel || 'stable'
  if (channel !== 'stable' && channel !== 'beta') fail(`channel 必须是 stable 或 beta：${channel}`)
  const minShellVersionCode = Number(requireOpt(args, 'min-shell-version-code'))
  const notesZh = args['notes-zh'] || null
  const notesEn = args['notes-en'] || null

  const m = JSON.parse(fs.readFileSync(path.join(engineDir, 'engine-manifest.json'), 'utf8'))
  const zipName = `engine-${m.engineVersion}-${m.engineSha16}.zip`
  const zipUrl = `https://github.com/${repo}/releases/download/${tag}/${zipName}`
  const readNotes = (file, fallback) => {
    if (file) {
      if (!fs.existsSync(file)) fail(`notes 文件不存在：${file}`)
      return fs.readFileSync(file, 'utf8')
    }
    return fallback
  }
  const manifestDoc = {
    format: 1,
    channel,
    engine: {
      version: m.engineVersion,
      dshVersion: m.dshVersion,
      nodeVersion: String(m.nodeVersion).replace(/^v/, ''),
    },
    zip: {
      name: zipName,
      size: m.archive.bytes,
      sha256: m.archive.sha256,
      urls: [zipUrl],
    },
    sig: { algo: 'ed25519', value: '', keyId: '' },
    compat: {
      minShellVersionCode,
      bridgeProtocol: 2,
      abi: [m.abi],
      minSdk: 34,
    },
    notes: {
      zh: readNotes(notesZh, `引擎 ${m.engineVersion}（dsh ${m.dshVersion} / Node ${m.nodeVersion}）。首次引擎发布。`),
      en: readNotes(notesEn, `Engine ${m.engineVersion} (dsh ${m.dshVersion} / Node ${m.nodeVersion}). First engine release.`),
    },
    publishedAt: Date.now(), // epoch millis（数字，与壳 EngineManifest.parse 的 optLong 口径一致；壳 canonical 含该字段）
    revertTo: null,
  }
  fs.mkdirSync(path.dirname(out), { recursive: true })
  fs.writeFileSync(out, JSON.stringify(manifestDoc, null, 2) + '\n')
  info(`manifest 生成：${out}（${fs.statSync(out).size} bytes；sig 待 sign 步骤填写）`)
}

// ---------------------------------------------------------------- sign
// 规范化口径必须与壳侧 android/src/com/dsh/shell/EngineManifest.kt canonicalWithoutSig 完全一致：
// 去 sig 对象、键名字典序（Java String.compareTo = UTF-16 码元序）、紧凑分隔符、数组保序、
// 字符串走标准 JSON 转义（等价 org.json JSONObject.quote）。publishedAt 为 epoch millis 数字。
function canonicalize(v) {
  if (v === null || v === undefined) return 'null'
  if (Array.isArray(v)) return '[' + v.map(canonicalize).join(',') + ']'
  if (typeof v === 'object') {
    const keys = Object.keys(v).sort((a, b) => (a < b ? -1 : a > b ? 1 : 0))
    return '{' + keys.map((k) => `${JSON.stringify(k)}:${canonicalize(v[k])}`).join(',') + '}'
  }
  if (typeof v === 'string') return JSON.stringify(v)
  return String(v)
}
// 壳侧口径（EngineManifest.kt canonicalWithoutSig(m: Manifest)）：值为 null/undefined/空串的键整键剔除
//（publishedAt/revertTo/engine.dshVersion/nodeVersion/notes.zh/en 的 takeIf 语义），数字 0 保留。
// 消费方 EngineUpdater 走 typed Manifest 路径（present-null → Kotlin null → 剔除），与 verify-prod-manifest.mjs 逐字节一致。
function canonicalWithoutSig(doc) {
  const strip = (v) => {
    if (v === null || v === undefined) return undefined
    if (typeof v === 'string' && v.length === 0) return undefined
    if (Array.isArray(v)) return v.map(strip).filter((x) => x !== undefined)
    if (typeof v === 'object') {
      const out = {}
      for (const k of Object.keys(v)) {
        const s = strip(v[k])
        if (s !== undefined) out[k] = s
      }
      return out
    }
    return v
  }
  const rest = strip(doc)
  delete rest.sig
  return canonicalize(rest)
}

function cmdSign(args) {
  const manifestFile = requireOpt(args, 'manifest')
  const keyId = requireOpt(args, 'key-id')
  const rawKey = process.env.ENGINE_SIGN_PRIVATE_KEY
  const keyFile = process.env.ENGINE_SIGN_KEY_FILE
  if (!rawKey && !keyFile) {
    fail('暂停点：未提供 Ed25519 私钥（ENGINE_SIGN_PRIVATE_KEY / ENGINE_SIGN_KEY_FILE 均未设置）。' +
      '私钥托管方式需用户拍板后再执行签名；本步骤不生成、不存放任何密钥。')
  }
  let keyPem
  if (rawKey) {
    const derB64 = Buffer.from(rawKey, 'base64').toString('base64')
    keyPem = `-----BEGIN PRIVATE KEY-----\n${derB64.match(/.{1,64}/g).join('\n')}\n-----END PRIVATE KEY-----\n`
  } else {
    keyPem = fs.readFileSync(keyFile, 'utf8')
  }
  let privateKey
  try {
    privateKey = createPrivateKey(keyPem)
  } catch (e) {
    fail(`私钥解析失败：${e.message}`)
  }
  const doc = JSON.parse(fs.readFileSync(manifestFile, 'utf8'))
  if (doc.sig.algo !== 'ed25519') fail('清单 sig.algo 必须是 ed25519（PRD §7.3）')
  // 签名载荷 = 去 sig 字段的规范化 JSON（与壳 EngineManifest.canonicalWithoutSig 逐字节一致）
  const canonical = canonicalWithoutSig(doc)
  const sig = edSign(null, Buffer.from(canonical, 'utf8'), privateKey) // Ed25519：digest 必须为 null
  doc.sig = { algo: 'ed25519', value: sig.toString('base64'), keyId }
  const written = Buffer.from(JSON.stringify(doc, null, 2) + '\n')
  fs.writeFileSync(manifestFile, written)
  // 签名后自验：按壳侧口径重新规范化落盘字节并验签，通过才算完成
  const publicKey = createPublicKey(privateKey)
  const doc2 = JSON.parse(written.toString('utf8'))
  const ok = edVerify(null, Buffer.from(canonicalWithoutSig(doc2), 'utf8'), publicKey, sig)
  if (!ok) fail('签名自验失败：清单规范化字节与签名不匹配')
  info(`sign PASS：${manifestFile}（sig.value=${sig.toString('base64').slice(0, 16)}… keyId=${keyId}，壳口径规范化自验通过；canonical ${canonical.length} bytes）`)
}

// ---------------------------------------------------------------- upload
async function cmdUpload(args) {
  const releaseDir = requireOpt(args, 'release-dir')
  const tag = requireOpt(args, 'tag')
  const repo = requireOpt(args, 'repo')
  const channel = args.channel || 'stable'
  const realUpload = !!args.upload
  const apiBase = args['api-base'] || 'https://api.github.com'
  const uploadBase = args['upload-base'] || 'https://uploads.github.com'

  const doc = JSON.parse(fs.readFileSync(path.join(releaseDir, 'engine-latest.json'), 'utf8'))
  if (doc.sig.value === '') fail('engine-latest.json 尚未签名（sig.value 为空）：先执行 sign 再上传')
  const zipName = doc.zip.name
  const assets = []
  const zipPath = path.join(releaseDir, zipName)
  const manifestFile = path.join(releaseDir, 'engine-latest.json')
  let shaSidecar = path.join(releaseDir, `${zipName}.sha256`)
  if (!fs.existsSync(shaSidecar)) {
    // sidecar 缺失时按 engine.sha256 口径即时生成（<sha256>␣␣<filename>），不静默跳过
    const zipSha = sha256File(zipPath)
    fs.writeFileSync(shaSidecar, `${zipSha}  ${zipName}\n`)
    info(`sidecar 生成：${path.basename(shaSidecar)}（zip sha256=${zipSha.slice(0, 12)}…）`)
  }
  const distTar = requireOpt(args, 'dist-tar')
  for (const f of [zipPath, manifestFile, shaSidecar, distTar]) {
    if (!fs.existsSync(f)) fail(`release-dir 缺文件：${f}`)
    assets.push(f)
  }

  const token = process.env.GITHUB_TOKEN || process.env.GH_TOKEN
  const repoDisplay = repo || 'OWNER/REPO'

  // tag 必须已存在于远端（本工具从不创建 tag）
  const ls = spawnSync('git', ['ls-remote', '--tags', `https://github.com/${repoDisplay}.git`, tag], { encoding: 'utf8' })
  const tagOnRemote = ls.status === 0 && ls.stdout.includes(`refs/tags/${tag}\n`)
  if (!tagOnRemote) {
    if (realUpload) fail(`tag '${tag}' 不存在于远端 ${repoDisplay}（tag 必须先推送，本工具不创建 tag）`)
    info(`[dry-run] tag '${tag}' 尚未在远端确认（真实上传前须先推送该 tag）`)
  }

  if (!realUpload) {
    info('')
    info('=== DRY-RUN plan（nothing uploaded）===')
    info(`tag            : ${tag}`)
    info(`repo           : ${repoDisplay}`)
    info(`token          : ${token ? 'present（never echoed）' : 'MISSING - 真实上传会在此失败'}`)
    info(`channel        : ${channel}${channel === 'beta' ? '（prerelease=true）' : ''}`)
    for (const f of assets) {
      info(`asset          : ${path.basename(f)} (${fs.statSync(f).size} bytes, sha256=${sha256File(f).slice(0, 12)}…)`)
    }
    info('planned calls  :')
    info(`  POST ${apiBase}/repos/${repoDisplay}/releases {tag_name:${tag}, draft:false, prerelease:${channel === 'beta'}}`)
    info(`  POST ${uploadBase}/repos/${repoDisplay}/releases/{id}/assets?name=<asset> × ${assets.length}`)
    info(`  GET  ${apiBase}/repos/${repoDisplay}/releases/tags/${tag}（核验资产名/大小/state）`)
    info('=== DRY-RUN done: PASS（仅计划）===')
    return
  }

  if (!token) fail('no GitHub token：设置 GITHUB_TOKEN（或 GH_TOKEN）后重试，绝不假成功')
  const headers = {
    Authorization: `Bearer ${token}`,
    Accept: 'application/vnd.github+json',
    'X-GitHub-Api-Version': '2022-11-28',
    'User-Agent': 'dsh-engine-publish',
  }
  const api = async (method, url, body = null, ctype = 'application/vnd.github+json', timeoutSec = 60) => {
    const reqHeaders = { ...headers }
    const opts = { method, headers: reqHeaders, signal: AbortSignal.timeout(timeoutSec * 1000) }
    if (body !== null) {
      opts.body = body instanceof Uint8Array ? body : new TextEncoder().encode(JSON.stringify(body))
      reqHeaders['Content-Type'] = ctype // 二进制资产必须 application/octet-stream，否则 GitHub 400 Invalid Content-Type
    }
    const res = await fetch(url, opts)
    const text = await res.text()
    if (!res.ok) fail(`GitHub API ${method} ${url} → ${res.status}: ${text.slice(0, 300)}`)
    return text ? JSON.parse(text) : null
  }

  // tag 已有 release 则复用（重跑不重复创建）；404 才新建
  let rel = null
  {
    const probe = await fetch(`${apiBase}/repos/${repoDisplay}/releases/tags/${tag}`, {
      method: 'GET', headers, signal: AbortSignal.timeout(60 * 1000),
    })
    if (probe.ok) rel = await probe.json()
  }
  if (!rel) {
    rel = await api('POST', `${apiBase}/repos/${repoDisplay}/releases`, {
      tag_name: tag,
      name: `DSHA engine ${tag.replace(/^engine-v/, 'v')}`,
      body: `引擎 ${doc.engine.version}（dsh ${doc.engine.dshVersion} / Node ${doc.engine.nodeVersion}）· channel=${channel} · sha256=${doc.zip.sha256}`,
      draft: false,
      prerelease: channel === 'beta',
    })
    info(`release created: id=${rel.id} url=${rel.html_url}`)
  } else {
    info(`release 已存在，复用：id=${rel.id} url=${rel.html_url}`)
  }
  // 大资产（engine.zip 177 MB）走 curl：undici fetch 有 300 s headers timeout，
  // 上传未完成即 HeadersTimeoutError；curl 无此限制且支持 --max-time。
  const curlUpload = (f) => new Promise((resolve, reject) => {
    const r = spawnSync('curl.exe', [
      '-sS', '-X', 'POST',
      '-H', `Authorization: Bearer ${token}`,
      '-H', 'Content-Type: application/octet-stream',
      '--data-binary', `@${f}`,
      '--max-time', '3600',
      `${uploadBase}/repos/${repoDisplay}/releases/${rel.id}/assets?name=${path.basename(f)}`,
    ], { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 })
    if (r.status !== 0) return reject(new Error(`curl exit ${r.status}: ${(r.stderr || '').slice(0, 200)}`))
    try { resolve(JSON.parse(r.stdout)) } catch (e) { reject(new Error(`asset 响应解析失败：${r.stdout.slice(0, 200)}`)) }
  })
  for (const f of assets) {
    const up = await curlUpload(f)
    info(`asset uploaded : ${up.name} state=${up.state} size=${up.size}`)
  }
  const final = await api('GET', `${apiBase}/repos/${repoDisplay}/releases/tags/${tag}`)
  const names = (final.assets || []).map((a) => a.name)
  const bad = (final.assets || []).filter((a) => a.state !== 'uploaded')
  if (bad.length || names.length < assets.length) fail(`post-upload 核验失败：assets=[${names.join(', ')}]`)
  info(`verified       : ${names.length} assets uploaded`)
  info(`release url    : ${final.html_url}`)
  info('=== UPLOAD done: PASS ===')
}

const [cmd, ...rest] = process.argv.slice(2)
const args = parseArgs(rest)
switch (cmd) {
  case 'archive': cmdArchive(args); break
  case 'manifest': cmdManifest(args); break
  case 'sign': cmdSign(args); break
  case 'upload': await cmdUpload(args); break
  default:
    fail(`unknown subcommand: ${cmd}（archive | manifest | sign | upload）`)
}
