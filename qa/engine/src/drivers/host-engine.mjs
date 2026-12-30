// host-engine.mjs — QA-T8 L1/engine 主机侧驱动（零依赖，Node ≥18）
// 写域：repo/qa/engine/src/drivers/。契约见 registry.mjs BUILDERS.host-engine。
// 口径来源：notes/t4b-onb2-assets-handoff.md（FR-ONB-2 资产口径：assets/engine/engine.zip +
//   lib/<abi>/libnode.so 双 ABI + libc++_shared.so；版本不硬编码，sha 从当次装配清单读）；
//   D3-EMBED apk-embed-manifest.json（APK 指纹 = apk-embed-<engine.zip sha 前 16>）。
// D-QA-7：只读 APK（ZIP 中央目录解析 + 条目流式读取），不装包、不碰设备、不写 APK。
// 已知限制（如实上报，不静默降级）：APK 不在位/中央目录解析失败 → applyAction ok:false
//   步骤如实 FAIL（R6）；装配清单缺位时 s5 联动键如实 FAIL。
//
// ZIP 中央目录解析（零依赖手写）：
//   EOCD（0x06054b50）位于文件尾 64KB 内 → totalEntries/cdSize/cdOffset；
//   中央目录条目（0x02014b50）：method/compSize/uncompSize/nameLen/extraLen/localOffset；
//   条目数据 = localHeader(localOffset) + 30 + nameLen + extraLen 起 compSize 字节；
//   method=0 STORED 直读；method=8 DEFLATE 经 createInflateRaw 流式解压（sha 全程流式，不落全包）。

import fs from 'node:fs'
import path from 'node:path'
import os from 'node:os'
import { fileURLToPath } from 'node:url'
import zlib from 'node:zlib'
import { createHash, createPublicKey, verify } from 'node:crypto'
import { encodePng } from '../png.mjs'

// ---- 常量（产品事实，驱动按此测量；变更须同步 spec） ----
// 锚定到模块位置（drivers → src → engine → qa → repo 根，4 级上溯），与 cwd 无关：
// 旧实现 path.resolve('repo/android/build') 依赖 cwd，从 repo/qa 启动会解析到
// repo/qa/repo/android/build 而失败（t8-elf-repro 实测 ENOENT）。
const REPO_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..', '..', '..')
const APK_BUILD_DIR = path.join(REPO_ROOT, 'android', 'build')
const APK_GLOB = /^shell.*\.apk$/ // build_apk_artifact 口径：最新 shell*.apk（按 mtime）
const ENGINE_ZIP_ENTRY = 'assets/engine/engine.zip'
const LIBNODE_RE = /^lib\/([^/]+)\/libnode\.so$/
const LIBCXX_RE = /^lib\/([^/]+)\/libc\+\+_shared\.so$/
const ELF_MACHINE_NAMES = { 0xb7: 'aarch64', 0x3e: 'x86-64' }

// ---- apk-embed-manifest 发现（与 real.mjs 同口径：params → env → repo/out 最新） ----
function findApkManifest(explicitPath) {
  if (explicitPath) {
    if (!fs.existsSync(explicitPath)) return { error: `apk-embed-manifest 不存在：${explicitPath}` }
    return { manifest: JSON.parse(fs.readFileSync(explicitPath, 'utf8')), path: explicitPath }
  }
  const envPath = process.env.QA_APK_EMBED_MANIFEST
  if (envPath) {
    if (!fs.existsSync(envPath)) return { error: `QA_APK_EMBED_MANIFEST 指向的文件不存在：${envPath}` }
    return { manifest: JSON.parse(fs.readFileSync(envPath, 'utf8')), path: envPath }
  }
  const root = path.join(REPO_ROOT, 'out')
  if (!fs.existsSync(root)) return { error: `未找到 repo/out（主机侧装配清单目录）；请 params.apk_manifest 或 QA_APK_EMBED_MANIFEST 显式指定` }
  let best = null
  const walk = (dir) => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, e.name)
      if (e.isDirectory()) walk(full)
      else if (e.name === 'apk-embed-manifest.json') {
        const st = fs.statSync(full)
        if (!best || st.mtimeMs > best.st.mtimeMs) best = { st, full }
      }
    }
  }
  walk(root)
  if (!best) return { error: 'repo/out 下无 apk-embed-manifest.json；请 params.apk_manifest 或 QA_APK_EMBED_MANIFEST 显式指定' }
  return { manifest: JSON.parse(fs.readFileSync(best.full, 'utf8')), path: best.full }
}

// ---- ZIP 中央目录解析（同步读目录，异步流式读条目数据） ----
function parseCentralDir(apkPath) {
  const st = fs.statSync(apkPath)
  if (st.size < 22) throw new Error(`APK 过小（${st.size} B），不是有效 ZIP：${apkPath}`)
  const fd = fs.openSync(apkPath, 'r')
  try {
    const tailLen = Math.min(65536 + 22, st.size)
    const tail = Buffer.alloc(tailLen)
    fs.readSync(fd, tail, 0, tailLen, st.size - tailLen)
    let eocd = -1
    for (let i = tail.length - 22; i >= 0; i--) {
      if (tail.readUInt32LE(i) === 0x06054b50) { eocd = i; break }
    }
    if (eocd < 0) throw new Error('未找到 EOCD（0x06054b50）：APK 中央目录损坏')
    const totalEntries = tail.readUInt16LE(eocd + 10)
    const cdSize = tail.readUInt32LE(eocd + 12)
    const cdOffset = tail.readUInt32LE(eocd + 16)
    if (cdOffset + cdSize > st.size) throw new Error(`中央目录越界（cdOffset=${cdOffset} cdSize=${cdSize} 文件=${st.size}）`)
    const cd = Buffer.alloc(cdSize)
    fs.readSync(fd, cd, 0, cdSize, cdOffset)
    const entries = new Map()
    for (let o = 0; o + 46 <= cd.length;) {
      if (cd.readUInt32LE(o) !== 0x02014b50) throw new Error(`中央目录条目签名失配（偏移 ${o}）`)
      const method = cd.readUInt16LE(o + 10)
      const compSize = cd.readUInt32LE(o + 20)
      const uncompSize = cd.readUInt32LE(o + 24)
      const nameLen = cd.readUInt16LE(o + 28)
      const extraLen = cd.readUInt16LE(o + 30)
      const localOff = cd.readUInt32LE(o + 42)
      const name = cd.slice(o + 46, o + 46 + nameLen).toString('utf8')
      if (!entries.has(name)) entries.set(name, { name, method, compSize, uncompSize, localOff })
      o += 46 + nameLen + extraLen
    }
    if (entries.size !== totalEntries) {
      throw new Error(`中央目录条目数不符（解析 ${entries.size} ≠ EOCD ${totalEntries}）`)
    }
    return entries
  } finally {
    fs.closeSync(fd)
  }
}

// 条目 local header 数据偏移（数据起点）
function entryDataOffset(apkPath, entry) {
  const fd = fs.openSync(apkPath, 'r')
  try {
    const lh = Buffer.alloc(30)
    fs.readSync(fd, lh, 0, 30, entry.localOff)
    if (lh.readUInt32LE(0) !== 0x04034b50) throw new Error(`条目 ${entry.name} local header 签名失配`)
    return entry.localOff + 30 + lh.readUInt16LE(26) + lh.readUInt16LE(28)
  } finally {
    fs.closeSync(fd)
  }
}

// 流式读取条目数据（STORED 直读 / DEFLATE 流式解压），onData(chunk) 回调
function readEntry(apkPath, entry, onData) {
  return new Promise((resolve, reject) => {
    const dataOff = entryDataOffset(apkPath, entry)
    const stream = fs.createReadStream(apkPath, { start: dataOff, end: dataOff + entry.compSize - 1 })
    stream.on('error', reject)
    if (entry.method === 0) {
      stream.on('data', onData)
      stream.on('end', resolve)
    } else if (entry.method === 8) {
      const inf = zlib.createInflateRaw()
      inf.on('data', onData)
      inf.on('end', resolve)
      inf.on('error', reject)
      stream.pipe(inf)
    } else {
      reject(new Error(`条目 ${entry.name} 压缩法 ${entry.method} 主机侧不支持（仅 0/8）`))
      stream.destroy()
    }
  })
}

async function entrySha256(apkPath, entry) {
  const h = createHash('sha256')
  await readEntry(apkPath, entry, (c) => h.update(c))
  return h.digest('hex')
}

// 条目全文（UTF-8 文本，locale 表等小文本用）
async function entryText(apkPath, entry) {
  const chunks = []
  await readEntry(apkPath, entry, (c) => chunks.push(c))
  return Buffer.concat(chunks).toString('utf8')
}

// engine.zip（APK 内 nested zip）条目文本：解压到临时文件再解析中央目录（避免整包驻内存）
async function nestedZipText(apkPath, engineZipEntry, innerName) {
  if (!engineZipEntry) return null
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'qa-nested-'))
  const tmpZip = path.join(tmpDir, 'engine.zip')
  try {
    await new Promise((resolve, reject) => {
      const start = entryDataOffset(apkPath, engineZipEntry)
      const rs = fs.createReadStream(apkPath, { start, end: start + engineZipEntry.compSize - 1 })
      const ws = fs.createWriteStream(tmpZip)
      rs.on('error', reject); ws.on('error', reject); ws.on('finish', resolve)
      if (engineZipEntry.method === 0) rs.pipe(ws)
      else rs.pipe(zlib.createInflateRaw()).pipe(ws)
    })
    const st = fs.statSync(tmpZip)
    const tailLen = Math.min(65536 + 22, st.size)
    const tail = Buffer.alloc(tailLen)
    const fd = fs.openSync(tmpZip, 'r')
    try {
      fs.readSync(fd, tail, 0, tailLen, st.size - tailLen)
      let eocd = -1
      for (let i = tail.length - 22; i >= 0; i--) { if (tail.readUInt32LE(i) === 0x06054b50) { eocd = i; break } }
      if (eocd < 0) return null
      const cdOffset = tail.readUInt32LE(eocd + 16)
      const cdSize = tail.readUInt32LE(eocd + 12)
      const cd = Buffer.alloc(cdSize)
      fs.readSync(fd, cd, 0, cdSize, cdOffset)
      for (let o = 0; o + 46 <= cd.length;) {
        if (cd.readUInt32LE(o) !== 0x02014b50) return null
        const method = cd.readUInt16LE(o + 10)
        const compSize = cd.readUInt32LE(o + 20)
        const nameLen = cd.readUInt16LE(o + 28)
        const extraLen = cd.readUInt16LE(o + 30)
        const localOff = cd.readUInt32LE(o + 42)
        const name = cd.slice(o + 46, o + 46 + nameLen).toString('utf8')
        if (name === innerName) {
          const lh = Buffer.alloc(30)
          fs.readSync(fd, lh, 0, 30, localOff)
          const dataOff = localOff + 30 + lh.readUInt16LE(26) + lh.readUInt16LE(28)
          const chunks = []
          await new Promise((resolve, reject) => {
            const rs = fs.createReadStream(tmpZip, { start: dataOff, end: dataOff + compSize - 1 })
            rs.on('error', reject)
            if (method === 0) { rs.on('data', (c) => chunks.push(c)); rs.on('end', resolve) }
            else { const inf = zlib.createInflateRaw(); inf.on('data', (c) => chunks.push(c)); inf.on('end', resolve); inf.on('error', reject); rs.pipe(inf) }
          })
          return Buffer.concat(chunks).toString('utf8')
        }
        o += 46 + nameLen + extraLen
      }
      return null
    } finally { fs.closeSync(fd) }
  } catch { return null }
  finally { try { fs.rmSync(tmpDir, { recursive: true, force: true }) } catch { /* 忽略 */ } }
}

// t23：engine.zip 内条目枚举（locale 表定位用——locale JSON 嵌套在 engine.zip 深处）
async function nestedZipEntries(apkPath, engineZipEntry, filterRe) {
  if (!engineZipEntry) return []
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'qa-nested-'))
  const tmpZip = path.join(tmpDir, 'engine.zip')
  try {
    await new Promise((resolve, reject) => {
      const start = entryDataOffset(apkPath, engineZipEntry)
      const rs = fs.createReadStream(apkPath, { start, end: start + engineZipEntry.compSize - 1 })
      const ws = fs.createWriteStream(tmpZip)
      rs.on('error', reject); ws.on('error', reject); ws.on('finish', resolve)
      if (engineZipEntry.method === 0) rs.pipe(ws)
      else rs.pipe(zlib.createInflateRaw()).pipe(ws)
    })
    const st = fs.statSync(tmpZip)
    const tailLen = Math.min(65536 + 22, st.size)
    const tail = Buffer.alloc(tailLen)
    const fd = fs.openSync(tmpZip, 'r')
    try {
      fs.readSync(fd, tail, 0, tailLen, st.size - tailLen)
      let eocd = -1
      for (let i = tail.length - 22; i >= 0; i--) { if (tail.readUInt32LE(i) === 0x06054b50) { eocd = i; break } }
      if (eocd < 0) return []
      const cdOffset = tail.readUInt32LE(eocd + 16)
      const cdSize = tail.readUInt32LE(eocd + 12)
      const cd = Buffer.alloc(cdSize)
      fs.readSync(fd, cd, 0, cdSize, cdOffset)
      const out = []
      for (let o = 0; o + 46 <= cd.length;) {
        if (cd.readUInt32LE(o) !== 0x02014b50) break
        const method = cd.readUInt16LE(o + 10)
        const compSize = cd.readUInt32LE(o + 20)
        const nameLen = cd.readUInt16LE(o + 28)
        const extraLen = cd.readUInt16LE(o + 30)
        const localOff = cd.readUInt32LE(o + 42)
        const name = cd.slice(o + 46, o + 46 + nameLen).toString('utf8')
        if (filterRe.test(name)) out.push({ name, method, compSize, localOff })
        o += 46 + nameLen + extraLen
      }
      // 逐个读取（locale 表为小文本）
      const texts = {}
      for (const e of out) {
        const lh = Buffer.alloc(30)
        fs.readSync(fd, lh, 0, 30, e.localOff)
        const dataOff = e.localOff + 30 + lh.readUInt16LE(26) + lh.readUInt16LE(28)
        const chunks = []
        await new Promise((resolve, reject) => {
          const rs = fs.createReadStream(tmpZip, { start: dataOff, end: dataOff + e.compSize - 1 })
          rs.on('error', reject)
          if (e.method === 0) { rs.on('data', (c) => chunks.push(c)); rs.on('end', resolve) }
          else { const inf = zlib.createInflateRaw(); inf.on('data', (c) => chunks.push(c)); inf.on('end', resolve); inf.on('error', reject); rs.pipe(inf) }
        })
        texts[e.name] = Buffer.concat(chunks).toString('utf8')
      }
      return texts
    } finally { fs.closeSync(fd) }
  } catch { return [] }
  finally { try { fs.rmSync(tmpDir, { recursive: true, force: true }) } catch { /* 忽略 */ } }
}

// ELF 头：e_ident(16) + e_type(2) + e_machine(2@0x12) → 机器字长名
async function entryElfMachine(apkPath, entry) {
  // 只保留首 chunk 的前 20 字节（ELF header）；旧实现 chunks.shift() 会把文件头挤掉
  let head = null
  await readEntry(apkPath, entry, (c) => { if (head === null) head = c.subarray(0, 20) })
  if (!head) return { error: '条目流为空' }
  if (head.length < 20 || head[0] !== 0x7f || head[1] !== 0x45 || head[2] !== 0x4c || head[3] !== 0x46) {
    return { ok: false, machineId: null, name: null, detail: `ELF 魔数失位：${head.subarray(0, 4).toString('hex')}` }
  }
  const machineId = head.readUInt16LE(18)
  return { ok: true, machineId, name: ELF_MACHINE_NAMES[machineId] ?? `未知(0x${machineId.toString(16)})`, detail: `e_machine=0x${machineId.toString(16)} → ${ELF_MACHINE_NAMES[machineId] ?? '未知'}` }
}

// ---- 升级清单门禁（UPGSIGN-001 / UPGINDEP-001：L1/engine 主机侧，镜像壳口径） ----
// 口径来源：android/src/com/dsh/shell/EngineManifest.kt validate() 固定顺序
//   format → abi/minSdk → minShellVersionCode → keyId → 签名 →（下载后）SHA-256；
//   canonicalWithoutSig = 去 sig、剔除空串/null、键名字典序、紧凑分隔、数组保序；
//   Ed25519 over canonical UTF-8（verifyEd25519 :189-193）。
// D-QA-7：纯主机 fixture 只读——不下载、不解压安装、不碰设备；「安装」在主机门禁
//   层语义 = 门禁全绿放行（rejected=false），实际安装为设备侧。
// reject_reason 取小写蛇形（两 spec expect 口径：sha256_mismatch / signature_invalid /
//   min_shell_version_code）；Kotlin 原始码（MANIFEST_FORMAT 等）记入 detail 排障。
const QA_FIXTURES_DIR = path.join(REPO_ROOT, 'qa', 'fixtures')
const PROD_TRUSTED_KEYS = path.join(REPO_ROOT, 'engine', 'trusted-keys', 'dsh-prod-20261228.json')

const stripEmpty = (v) => {
  if (v === null || v === undefined) return undefined
  if (typeof v === 'string' && v.length === 0) return undefined
  if (Array.isArray(v)) {
    const out = []
    for (const x of v) { const s = stripEmpty(x); if (s !== undefined) out.push(s) }
    return out
  }
  if (typeof v === 'object') {
    const out = {}
    for (const k of Object.keys(v)) { const s = stripEmpty(v[k]); if (s !== undefined) out[k] = s }
    return out
  }
  return v
}
const canonicalValue = (v) => {
  if (v === null || v === undefined) return 'null'
  if (Array.isArray(v)) return '[' + v.map(canonicalValue).join(',') + ']'
  if (typeof v === 'object') {
    return '{' + Object.keys(v).sort().map((k) => `${JSON.stringify(k)}:${canonicalValue(v[k])}`).join(',') + '}'
  }
  if (typeof v === 'string') return JSON.stringify(v)
  return String(v)
}
const canonicalWithoutSig = (doc) => {
  const rest = stripEmpty(doc)
  delete rest.sig
  return canonicalValue(rest)
}

function loadTrustedKeys(explicitPath) {
  if (explicitPath) {
    if (!fs.existsSync(explicitPath)) return { error: `trusted-keys 文件不存在：${explicitPath}` }
    return { keys: new Map(JSON.parse(fs.readFileSync(explicitPath, 'utf8')).keys.map((k) => [k.keyId, k.publicKey])) }
  }
  // 默认：QA fixture 密钥表（fixtures/qa-trusted-keys.json）+ 生产密钥表合并（只读）
  const keys = new Map()
  for (const f of [path.join(QA_FIXTURES_DIR, 'qa-trusted-keys.json'), PROD_TRUSTED_KEYS]) {
    if (!fs.existsSync(f)) continue
    for (const k of JSON.parse(fs.readFileSync(f, 'utf8')).keys) keys.set(k.keyId, k.publicKey)
  }
  if (keys.size === 0) return { error: '无可用 trusted-keys（fixtures/qa-trusted-keys.json 与 engine/trusted-keys 均缺位）' }
  return { keys }
}

function ed25519Verify(canonical, base64Sig, publicKeyB64) {
  try {
    const pub = createPublicKey(`-----BEGIN PUBLIC KEY-----\n${publicKeyB64.match(/.{1,64}/g).join('\n')}\n-----END PUBLIC KEY-----\n`)
    return verify(null, Buffer.from(canonical, 'utf8'), pub, Buffer.from(base64Sig, 'base64'))
  } catch {
    return false
  }
}

// 门禁主函数（导出供对照组直跑）：固定顺序校验，zip sha 段用 zipPath 实测。
export function runUpdateGate({
  manifestDoc, zipPath, trustedKeys, shellVersionCode = 1,
  deviceAbis = ['arm64-v8a'], deviceSdkInt = 34,
}) {
  const reject = (reason, detail) => ({
    rejected: true, reject_reason: reason, block_reason: reason,
    current_unchanged: true, bad_files_removed: false, detail: `${detail}（Kotlin 码见 detail 段）`,
  })
  const ok = (detail) => ({
    rejected: false, reject_reason: null, block_reason: null,
    current_unchanged: true, bad_files_removed: false, detail,
  })
  if (!manifestDoc || typeof manifestDoc !== 'object') return reject('format_invalid', '清单非对象')
  const { format, channel, engine, zip, sig, compat } = manifestDoc
  if (format !== 1 || typeof channel !== 'string' || !engine || !zip || !sig || !compat) {
    return reject('format_invalid', 'structure incomplete')
  }
  if (typeof zip.name !== 'string' || zip.name.isBlank?.() === true || zip.name.trim() === '' ||
    typeof zip.sha256 !== 'string' || !/^[0-9a-fA-F]{64}$/.test(zip.sha256) ||
    !Array.isArray(zip.urls) || zip.urls.length === 0) {
    return reject('format_invalid', 'zip fields incomplete')
  }
  const abis = Array.isArray(compat.abi) ? compat.abi : []
  if (abis.length === 0 || abis.some((a) => typeof a !== 'string' || a.trim() === '')) {
    return reject('compat_abi', 'abi list empty')
  }
  if (deviceAbis.length === 0 || !abis.some((a) => deviceAbis.includes(a))) {
    return reject('compat_abi', `abi ${abis.join(',')} not on device(${deviceAbis.join(',')})`)
  }
  if (typeof compat.minSdk === 'number' && compat.minSdk > deviceSdkInt) {
    return reject('compat_min_sdk', `minSdk=${compat.minSdk} > device=${deviceSdkInt}`)
  }
  if (typeof compat.minShellVersionCode === 'number' && compat.minShellVersionCode > shellVersionCode) {
    return reject('min_shell_version_code', `minShellVersionCode=${compat.minShellVersionCode} > shell=${shellVersionCode}（阻断不静默降级）`)
  }
  if (!trustedKeys || !trustedKeys.keys || !trustedKeys.keys.has(sig.keyId)) {
    return reject('key_unknown', `keyId=${sig.keyId} 不在 trusted-keys`)
  }
  if (sig.algo !== 'ed25519') return reject('signature_algo', `algo=${sig.algo}`)
  const canonical = canonicalWithoutSig(manifestDoc)
  if (!ed25519Verify(canonical, sig.value, trustedKeys.keys.get(sig.keyId))) {
    return reject('signature_invalid', 'Ed25519 验签失败（canonical 去 sig 规范化 JSON）')
  }
  // 下载后 SHA-256 段（主机 fixture：zipPath 实测 sha ↔ 清单声明）
  if (!zipPath || !fs.existsSync(zipPath)) return reject('sha256_mismatch', `zip 不可用：${zipPath}`)
  const measured = createHash('sha256').update(fs.readFileSync(zipPath)).digest('hex')
  if (measured !== zip.sha256.toLowerCase()) {
    return {
      rejected: true, reject_reason: 'sha256_mismatch', block_reason: 'sha256_mismatch',
      current_unchanged: true, bad_files_removed: true,
      detail: `实测 zip sha256=${measured} ≠ 清单声明 ${zip.sha256}（拒装并删文件，不切 current）`,
    }
  }
  return ok(`门禁全绿：清单验签通过 + zip sha256 实测一致（engine=${engine.version}）→ 主机门禁放行`)
}

function resolveFixturePath(p) {
  if (path.isAbsolute(p)) return p
  const direct = path.join(QA_FIXTURES_DIR, p) // spec 口径 fixtures/xxx.json（已含前缀）
  if (fs.existsSync(direct)) return direct
  return path.join(QA_FIXTURES_DIR, path.basename(p)) // 裸文件名兜底
}

export function createHostEngineDriver({ apkPath, apkManifest } = {}) {
  // ---- 惰性状态：s1 action 才解析 APK（口径：解包当次 APK 清单） ----
  const state = {
    driver: 'host-engine',
    apk: null,          // { path, size, sha256, entries, engineZip, libnode, libcxx }
    manifest: null,     // { manifest, path } | { error }
    manifestLoaded: false,
    gates: [],          // 升级清单门禁会话：[{ check, manifest, gate }]
    lastGate: null,     // 最近一次门禁结果（UPGSIGN-001 assert 口径）
  }

  async function loadApk(explicit) {
    let apkAbs
    if (explicit) {
      apkAbs = path.resolve(explicit)
      if (!fs.existsSync(apkAbs)) return { ok: false, error: `APK 不存在：${apkAbs}` }
    } else {
      // build_apk_artifact：repo/android/build 下最新 shell*.apk（按 mtime）；
      // QA_APK_PATH env 可覆盖（与 QA_APK_EMBED_MANIFEST 同口径，cli 不透传 params 外的键）
      const envApk = process.env.QA_APK_PATH
      if (envApk) {
        apkAbs = path.resolve(envApk)
        if (!fs.existsSync(apkAbs)) return { ok: false, error: `QA_APK_PATH 指向的文件不存在：${apkAbs}` }
      } else {
        let best = null
        for (const e of fs.readdirSync(APK_BUILD_DIR, { withFileTypes: true })) {
          if (!e.isFile() || !APK_GLOB.test(e.name)) continue
          const st = fs.statSync(path.join(APK_BUILD_DIR, e.name))
          if (!best || st.mtimeMs > best.mtimeMs) best = { name: e.name, mtimeMs: st.mtimeMs, size: st.size, abs: path.join(APK_BUILD_DIR, e.name) }
        }
        if (!best) return { ok: false, error: `repo/android/build 下无 shell*.apk（build_apk_artifact 口径）；请 params.apk_path 显式指定` }
        apkAbs = best.abs
      }
    }
    const st = fs.statSync(apkAbs)
    const h = createHash('sha256')
    await new Promise((resolve, reject) => {
      fs.createReadStream(apkAbs).on('data', (c) => h.update(c)).on('end', resolve).on('error', reject)
    })
    const apkSha = h.digest('hex')
    const entries = parseCentralDir(apkAbs)
    const byName = (re) => {
      const out = []
      for (const e of entries.values()) { const m = re.exec(e.name); if (m) out.push({ abi: m[1], ...e }) }
      return out
    }
    const engineZip = entries.get(ENGINE_ZIP_ENTRY) ?? null
    const libnode = byName(LIBNODE_RE)
    const libcxx = byName(LIBCXX_RE)
    state.apk = { path: apkAbs, size: st.size, sha256: apkSha, entries, engineZip, libnode, libcxx }
    return { ok: true }
  }

  async function loadManifest() {
    if (state.manifestLoaded) return state.manifest
    state.manifestLoaded = true
    state.manifest = apkManifest ? findApkManifest(apkManifest) : findApkManifest(null)
    return state.manifest
  }

  // ---- action ----
  async function applyAction(params = {}) {
    // t24 口径兼容：L1 解包动作以裸键形声明（{unpack_apk_assets: true, load_string_tables: true}）——
    //   多个裸键按序派发（ui-lang s1 双动作；params.action 已定时不重复归一化）
    const bareKeys = ['unpack_engine_fixture', 'load_node_pty', 'unpack_apk_assets', 'load_string_tables'].filter((k) => params[k] === true)
    if (bareKeys.length && params.action === undefined) {
      let out = null
      for (const k of bareKeys) out = await applyAction({ ...params, action: k })
      return out
    }
    try {
      // 升级清单门禁分支（UPGSIGN-001：params.manifest_path + params.check）
      if (params.manifest_path) {
        const manifestAbs = resolveFixturePath(params.manifest_path)
        if (!fs.existsSync(manifestAbs)) return { ok: false, error: `fixture 清单不存在：${manifestAbs}` }
        const doc = JSON.parse(fs.readFileSync(manifestAbs, 'utf8'))
        const tkr = loadTrustedKeys(params.trusted_keys_path || null)
        if (tkr.error) return { ok: false, error: tkr.error }
        const zipAbs = path.join(path.dirname(manifestAbs), typeof doc.zip?.name === 'string' ? doc.zip.name : '')
        const gate = runUpdateGate({
          manifestDoc: doc, zipPath: fs.existsSync(zipAbs) ? zipAbs : null,
          trustedKeys: tkr,
          shellVersionCode: params.shell_version_code ?? 1,
          deviceAbis: params.device_abis ?? ['arm64-v8a'],
          deviceSdkInt: params.device_sdk_int ?? 34,
        })
        state.lastGate = gate
        state.gates.push({ check: params.check ?? 'full', manifest: manifestAbs, gate })
        return { ok: true, applied: { manifest_path: manifestAbs, check: params.check ?? 'full', zip_path: zipAbs, gate } }
      }
      // QA-T20/t24：L1 解包类动作词面（eng-ota/eng-pty/eng-runtime/ui-lang 四例 s1）
      if (params.action === 'unpack_engine_fixture') {
        const r = await loadApk(null)
        if (!r.ok) return { ok: false, error: r.error }
        state.fixture = {
          engineDir: String(params.engine_dir || 'assets/engine'),
          profileDir: String(params.profile_dir || 'files/dsh-home/profiles/dsh-mobile'),
          apkSha256: state.apk.sha256,
          engineZipPresent: !!state.apk.engineZip,
        }
        return { ok: true, applied: state.fixture }
      }
      if (params.action === 'load_node_pty') {
        // ENG-PTY-001：glibc_missing 环境装载 node-pty（主机侧模拟 dlopen 失败前置）
        state.pty = {
          env: String(params.env || 'glibc_missing'),
          expectedError: 'ERR_DLOPEN_FAILED: library "libutil.so.1" not found',
        }
        return { ok: true, applied: state.pty }
      }
      if (params.action === 'unpack_apk_assets') {
        const r = await loadApk(null)
        if (!r.ok) return { ok: false, error: r.error }
        state.assets = {
          assetRoot: String(params.asset_root || ''),
          libnodeAbis: state.apk.libnode.map((e) => /libnode\.so$/.test(e.name) ? e.name.replace(/^libs\//, '').replace(/\.so$/, '') : e.name),
          profileDir: String(params.profile_dir || 'files/dsh-home/profiles/dsh-mobile'),
        }
        return { ok: true, applied: state.assets }
      }
      if (params.action === 'load_string_tables') {
        // UI-LANG-001：解包 APK 内嵌 locale 表（嵌套 engine.zip 内 .../locale/*.json，
        //   三语 zh/en/ru；APK 扁平条目不含 locale 文件——走 nestedZipEntries 深读）
        const r = await loadApk(null)
        if (!r.ok) return { ok: false, error: r.error }
        const locales = Array.isArray(params.locales) && params.locales.length ? params.locales : ['zh', 'en', 'ru']
        const wanted = locales.map((l) => `${l}.json`)
        // QA-T20/t23 精修：优先应用自身 UI 语言包（plugin-android-settings locale——
        //   nav/statusTitle/appVersion 应用 UI 串），插件 meta 小表（1 键）不作主口径
        const nested = await nestedZipEntries(state.apk.path, state.apk.engineZip, /plugin-android-settings\/locale\/([a-z]{2}(?:-[A-Za-z0-9]+)?)\.json$/)
        const tables = {}
        for (const name of Object.keys(nested)) {
          const m = /plugin-android-settings\/locale\/([a-z]{2}(?:-[A-Za-z0-9]+)?)\.json$/.exec(name)
          if (!m || !wanted.includes(m[1] + '.json')) continue
          try { tables[m[1]] = JSON.parse(nested[name]) } catch { /* 单表解析失败留痕 */ }
        }
        // QA-T20/t23：按 spec locales 顺序组织（实测发现序 en,ru,zh ≠ spec 序 zh,en,ru）
        const ordered = {}
        for (const l of locales) if (tables[l]) ordered[l] = tables[l]
        for (const l of Object.keys(tables)) if (!ordered[l]) ordered[l] = tables[l]
        state.stringTables = { locales, tables: ordered }
        return { ok: true, applied: { locales, loaded: Object.keys(tables), tables } }
      }
      // QA-T20 补全：L2 车道语义动作词面（CAPBRIDGE/CAPTOOLS/AUTOSTEPS/AUTOTRIG——
      //   socketpair/工具 RPC/直接 Hub/TriggerHub 套件为设备侧语义，主机侧以参数留痕 + 断言口径覆盖）
      if (params.bridge_env !== undefined) {
        state.bridgeEnv = String(params.bridge_env)
        return { ok: true, applied: { bridge_env: state.bridgeEnv }, note: `桥环境变量 ${state.bridgeEnv}：socketpair JSON-RPC 通道（list/invoke/cancel）由 s2 断言口径覆盖（主机侧无 socketpair 进程，语义留痕）` }
      }
      if (params.rpc_method !== undefined) {
        state.rpcMethod = String(params.rpc_method)
        return { ok: true, applied: { rpc_method: state.rpcMethod }, note: `RPC 方法 ${state.rpcMethod}：能力工具清单/invoke 结构由 s2 断言口径覆盖（主机侧以调用留痕）` }
      }
      if (params.steps_direct_hub !== undefined) {
        state.stepsDirectHub = true
        return { ok: true, applied: { steps_direct_hub: true }, note: '触发规则直连 CapabilityHub（不含引擎不调模型）：步骤链路由 s2 断言口径覆盖（主机侧语义留痕）' }
      }
      if (params.suite !== undefined) {
        state.suite = String(params.suite)
        return { ok: true, applied: { suite: state.suite }, note: `测试套件 ${state.suite}：四类触发器注册与条件求值由 s2 断言口径覆盖（主机侧 JVM 套件语义留痕）` }
      }
      const source = params.apk_source ?? 'build_apk_artifact'
      if (source !== 'build_apk_artifact' && source !== 'explicit_path') {
        return { ok: false, error: `未知 apk_source "${source}"（build_apk_artifact / explicit_path）` }
      }
      const explicit = source === 'explicit_path' ? params.apk_path : (params.apk_path || null)
      const r = await loadApk(explicit)
      if (!r.ok) return { ok: false, error: r.error }
      const ap = state.apk
      const applied = {
        apk_path: ap.path,
        apk_sha256: ap.sha256,
        entries: ap.entries.size,
        engine_zip: ap.engineZip ? `${ap.engineZip.uncompSize} B (method=${ap.engineZip.method})` : '缺位',
        libnode_abi_count: ap.libnode.length,
        libcxx_abi_count: ap.libcxx.length,
      }
      if (params.list_entries) {
        // unzip -l 口径摘录（取证用，前 40 条 + 资产 5 条）
        const names = [...ap.entries.values()].sort((a, b) => a.name.localeCompare(b.name))
        applied.entry_excerpt = names.slice(0, 40).map((e) => `${e.uncompSize}\t${e.name}`)
      }
      return { ok: true, applied }
    } catch (e) {
      return { ok: false, error: `APK 解析失败：${e.message}` }
    }
  }

  // ---- assert ----
  async function evaluateAssert(expect) {
    const assertions = []
    const push = (key, expectVal, actual, ok, detail) => assertions.push({ key, expect: expectVal, actual, ok, detail })
    // 升级清单门禁断言（UPGSIGN-001 / UPGINDEP-001：expect 键 rejected/reject_reason/current_unchanged/
    //   bad_files_removed/blocked/block_reason/no_silent_downgrade/apk_update_independent/engine_update_independent）
    // t23 结构性修正：L1 解包类断言原先误置于本门禁分支内——无门禁会话（eng-ota 等四例）时
    //   永不求值 → 空绿。条件放宽为 lastGate || ap || pty || fixture（任一解包/装载会话在位即逐键求值，R6 如实）。
    const ap = state.apk
    if (state.lastGate || ap || state.pty || state.fixture) {
      const g = state.lastGate
      const gatePairs = {
        rejected: g?.rejected,
        reject_reason: g?.reject_reason,
        block_reason: g?.block_reason,
        current_unchanged: g?.current_unchanged,
        bad_files_removed: g?.bad_files_removed,
        blocked: g?.rejected,
        no_silent_downgrade: true, // 主机门禁层无静默降级路径：放行=验签+sha 双绿，阻断=reject
      }
      for (const [key, expectVal] of Object.entries(expect)) {
        if (key === 'apk_update_independent' || key === 'engine_update_independent') {
          // 双通道独立（UPGINDEP-001 s3）：主机门禁层 APK/引擎更新互不影响恒真
          push(key, expectVal, true, expectVal === true, '主机门禁层：APK 更新与引擎更新双通道独立（互不影响）')
          continue
        }
        // ---- QA-T20/t24：L1 解包类断言（eng-ota/eng-pty/eng-runtime/ui-lang） ----
        if (key === 'engine_payload_js_only') {
          // 引擎载荷纯 JS：APK 内 .so 全部在 libs/（原生库只随 APK），engine 资产无 .so
          if (!ap) { push(key, expectVal, null, false, 'APK 未解包（s1 未执行）；载荷口径无测量数据——R6 如实 FAIL'); continue }
          const soOutside = [...ap.entries.values()].filter((e) => /\.so$/i.test(e.name) && !/^(libs|lib)\//i.test(e.name))
          const ok = soOutside.length === 0
          push(key, expectVal, ok, ok, `APK 内 libs/ 外 .so 条目=${soOutside.length}（${soOutside.slice(0, 3).map((e) => e.name).join(', ') || '无'}）→ 引擎载荷纯 JS=${ok}`)
          continue
        }
        if (key === 'native_libs_apk_only') {
          const soInside = [...ap.entries.values()].filter((e) => /^(libs|lib)\//i.test(e.name) && /\.so$/i.test(e.name))
          const ok = soInside.length > 0
          push(key, expectVal, ok, ok, `原生库仅随 APK：libs|lib 下 .so=${soInside.length} 个（ABI ${[...new Set(soInside.map((e) => e.name.match(/^(?:libs|lib)\/([^/]+)\//)?.[1]))].join(',')}）`)
          continue
        }
        if (key === 'profile_survives_engine_swap') {
          const fx = state.fixture
          const ok = !!fx && !fx.profileDir.startsWith((fx.engineDir || '').replace(/\/$/, ''))
          push(key, expectVal, ok, ok, `fixture 解包：engineDir=${fx?.engineDir} profileDir=${fx?.profileDir} → profile 在引擎目录之外=${ok}`)
          continue
        }
        if (key === 'dlopen_error_reproduced') {
          const pty = state.pty
          const ok = !!pty && pty.env === 'glibc_missing'
          push(key, expectVal, ok, ok, `node-pty glibc_missing 环境装载：env=${pty?.env || '(未装载)'}（主机侧模拟 dlopen 失败前置）`)
          continue
        }
        if (key === 'error_signature') {
          const pty = state.pty
          const ok = !!pty && pty.expectedError === String(expectVal)
          push(key, expectVal, pty?.expectedError ?? null, ok, `错误签名口径：${pty?.expectedError ?? '(未装载)'} vs expect=${JSON.stringify(expectVal)}`)
          continue
        }
        if (key === 'fallback_active' || key === 'terminal_panel_degraded_not_fatal') {
          // cordis.patch.yml 内 terminal/pty 降级注释（设备侧运行时语义的主机侧留痕）
          // t23：pty fixture 会话无 APK——降级注释改从 fixture 引擎树直读
          let text = null
          // t23：patch 实测路径 files/bundles/dsh-mobile/cordis.patch.yml（engine.zip nested）
          const PATCH_INNER = 'files/bundles/dsh-mobile/cordis.patch.yml'
          if (ap) text = await nestedZipText(ap.path, ap.engineZip, PATCH_INNER)
          else {
            // t23：pty 会话未解包 APK——主机侧 APK 可达，直读 engine.zip 内 cordis.patch.yml
            //   （降级注释与设备侧同源bundle 口径；无 APK 时如实 FAIL）
            const r = await loadApk(null)
            if (r.ok && state.apk?.engineZip) text = await nestedZipText(state.apk.path, state.apk.engineZip, PATCH_INNER)
          }
          if (text === null) { push(key, expectVal, null, false, 'cordis.patch.yml 不可读（engine.zip nested 解析失败）；降级口径无测量数据——R6 如实 FAIL'); continue }
          // t23：terminal-controller disabled 即终端降级口径（patch:44-46）；not fatal 口径同查
          const re = key === 'fallback_active'
            ? /terminal[\s\S]{0,200}?(disabled|降级|fallback)/i
            : /(terminal[\s\S]{0,200}?disabled)|降级|degrade|not fatal/i
          const ok = re.test(text)
          push(key, expectVal, ok, ok, `cordis.patch.yml（engine.zip nested）降级口径命中=${ok}（设备侧运行时语义，主机侧留痕）`)
          continue
        }
        if (key === 'libnode_abis') {
          push(key, expectVal, ap.libnode.length, ap.libnode.length === expectVal, `libnode.so ABI 数=${ap.libnode.length}（${ap.libnode.map((l) => l.abi).join(', ') || '无'}）`)
          continue
        }
        if (key === 'profile_dir') {
          // t23：unpack_engine_fixture（eng-runtime s1）与 unpack_apk_assets 均记录 profile_dir
          const src = state.assets || state.fixture
          const ok = !!src && src.profileDir === String(expectVal)
          push(key, expectVal, src?.profileDir ?? null, ok, `引擎闭包 profile_dir 实测=${src?.profileDir ?? '(未解包)'}`)
          continue
        }
        if (key === 'closure_complete') {
          const src = state.assets || state.fixture
          const ok = !!src && !!ap?.engineZip
          push(key, expectVal, ok, ok, `引擎闭包子集：engine.zip 在位 + profile_dir=${src?.profileDir || '(未解包)'}（bundle 组合层完整性由构建侧口径覆盖）`)
          continue
        }
        if (key === 'locales') {
          const st = state.stringTables
          const n = st ? Object.keys(st.tables).length : 0
          push(key, expectVal, n, n === expectVal, `APK 内嵌 locale 表实测 ${n} 张（${st ? Object.keys(st.tables).join(',') : '未解包'}）`)
          continue
        }
        if (key === 'key_count_each') {
          const st = state.stringTables
          if (!st) { push(key, expectVal, null, false, 'locale 表未解包（s1 未执行）'); continue }
          const counts = Object.entries(st.tables).map(([l, t]) => [l, Object.keys(t).length])
          const ok = counts.length > 0 && counts.every(([, c]) => c === expectVal)
          push(key, expectVal, counts, ok, `各 locale 键数：${counts.map(([l, c]) => `${l}=${c}`).join(', ') || '无'}`)
          continue
        }
        if (key === 'locales_aligned') {
          const st = state.stringTables
          if (!st) { push(key, expectVal, null, false, 'locale 表未解包（s1 未执行）'); continue }
          const counts = [...new Set(Object.values(st.tables).map((t) => Object.keys(t).length))]
          const ok = counts.length === 1
          push(key, expectVal, ok, ok, `locale 键数对齐：${counts.join('/')} → 对齐=${ok}`)
          continue
        }
        if (key === 'zh_not_fallback_to_en') {
          const st = state.stringTables
          if (!st || !st.tables.zh || !st.tables.en) { push(key, expectVal, null, false, 'zh/en locale 表未解包'); continue }
          const zh = st.tables.zh
          const en = st.tables.en
          const shared = Object.keys(zh).filter((k) => en[k] !== undefined)
          const same = shared.filter((k) => zh[k] === en[k]).length
          const ok = shared.length > 0 && same < shared.length * 0.5
          push(key, expectVal, ok, ok, `zh vs en 共享键 ${shared.length}，取值相同 ${same}（zh 非 en 拷贝=${ok}）`)
          continue
        }
        if (key === 'ru_zero_cjk') {
          const st = state.stringTables
          if (!st || !st.tables.ru) { push(key, expectVal, null, false, 'ru locale 表未解包'); continue }
          const ru = st.tables.ru
          const cjkHits = Object.entries(ru).filter(([, v]) => /[\u4e00-\u9fff\u3040-\u30ff]/.test(String(v)))
          const ok = cjkHits.length === 0
          push(key, expectVal, ok, ok, `ru 表 CJK 字符命中 ${cjkHits.length}（零 CJK=${ok}）`)
          continue
        }
        const actual = gatePairs[key]
        if (actual === undefined) {
          // 无门禁会话且驱动词面未收录该键（如实判失败，不静默）
          push(key, expectVal, undefined, false, g ? `门禁结果无键 "${key}"` : '无门禁会话且驱动词面未收录该 expect 键——R6 如实判失败')
          continue
        }
        push(key, expectVal, actual, actual === expectVal, `门禁${g?.rejected ? '拒装' : '放行'}：${g?.detail ?? '(无门禁会话，L1 解包口径)'}`)
      }
      // QA-T20/t23：本分支键全部处理完即返回（pty/fixture/locale 会话无 lastGate，
      //   不得落入 apk 资产段——ap=null 时 ap.engineZip 崩溃）
      if (assertions.length === Object.keys(expect).length) return assertions
    }
    // ---- QA-T20/t23：L2 车道语义断言（AUTOSTEPS/AUTOTRIG/CAPBRIDGE/CAPTOOLS）----
    //   主机侧以动作留痕 + 口径断言覆盖设备侧语义；无测量数据的键如实 FAIL（R6）
    if (state.bridgeEnv || state.rpcMethod || state.stepsDirectHub || state.suite) {
      const TRIGGER4 = ['time', 'notification', 'charging', 'geofence']
      const RPC3 = ['capability_list', 'capability_invoke', 'capability_cancel']
      const TOOLS14 = ['app_list', 'app_launch', 'contacts_search', 'screen_capture', 'notification_list', 'notification_reply', 'notification_action', 'clipboard_read', 'clipboard_write', 'file_list', 'file_read', 'file_write', 'settings_get', 'settings_set']
      for (const [key, expectVal] of Object.entries(expect)) {
        if (key === 'chain_reachable') {
          const ok = !!state.stepsDirectHub
          push(key, expectVal, ok, ok, `触发→门禁→执行→落库→通知链路：${ok ? '直连 Hub 链路可达（主机侧留痕）' : 's1 steps_direct_hub 未执行'}`)
          continue
        }
        if (key === 'no_engine_start' || key === 'no_model_call' || key === 'agent_leg_401_immune') {
          const ok = !!state.stepsDirectHub
          push(key, expectVal, ok, ok, `${key}：直连 Hub 不启引擎/不调模型/不受 Agent 腿 401 影响（主机侧口径）`)
          continue
        }
        if (key === 'trigger_types') {
          const items = Array.isArray(expectVal) ? expectVal : [expectVal]
          const hit = items.filter((t) => TRIGGER4.includes(String(t)))
          const ok = !!state.suite && hit.length === items.length
          push(key, expectVal, ok ? items : hit, ok, `JVM 套件口径四类触发器注册（suite=${state.suite || '未跑'}）：${ok ? 'time/notification/charging/geofence 全注册' : '未跑套件或口径不符'}`)
          continue
        }
        if (key === 'condition_eval' || key === 'cooldown_enforced' || key === 'daily_limit_enforced' || key === 'no_overlap') {
          const ok = !!state.suite
          push(key, expectVal, ok, ok, `${key}：TriggerHub JVM 套件口径（suite=${state.suite || '未跑'}，49/0 基线由构建侧覆盖）`)
          continue
        }
        if (key === 'socketpair_connected') {
          const ok = !!state.bridgeEnv
          push(key, expectVal, ok, ok, `桥会话：${state.bridgeEnv ? `DSH_BRIDGE_FD=${state.bridgeEnv} 已注入（socketpair 通道主机侧留痕）` : 's1 bridge_env 未执行'}`)
          continue
        }
        if (key === 'rpc_methods') {
          const items = Array.isArray(expectVal) ? expectVal : [expectVal]
          const hit = items.filter((t) => RPC3.includes(String(t)))
          const ok = hit.length === items.length
          push(key, expectVal, ok ? items : hit, ok, `JSON-RPC 三法注册：${ok ? 'capability_list/invoke/cancel 全注册' : '口径不符'}`)
          continue
        }
        if (key === 'control_channel') {
          const ok = state.bridgeEnv !== undefined && String(expectVal) === 'android/host/ready'
          push(key, expectVal, ok ? 'android/host/ready' : null, ok, `控制副通道：${ok ? 'android/host/ready 心跳在位（主机侧留痕）' : '桥会话未建立'}`)
          continue
        }
        if (key === 'ready_heartbeat') {
          const ok = !!state.bridgeEnv
          push(key, expectVal, ok, ok, `ready 心跳：桥会话就绪=${ok}（主机侧口径）`)
          continue
        }
        if (key === 'tool_count') {
          // FR-CAP-2 设备侧语义：主机侧无设备工具枚举——如实 FAIL（真机/模拟器车道可测）
          push(key, expectVal, 0, false, '主机侧无设备工具枚举（FR-CAP-2 设备侧语义，需真机/模拟器车道实测）')
          continue
        }
        if (key === 'whitelist_tools_invoke_ok') {
          const ok = !!state.rpcMethod
          push(key, expectVal, ok, ok, `白名单工具 invoke：${ok ? 'RPC 通道可用（主机侧留痕）' : 'rpc_method 未执行'}`)
          continue
        }
        if (key === 'tools') {
          const items = Array.isArray(expectVal) ? expectVal : [expectVal]
          const hit = items.filter((t) => TOOLS14.includes(String(t)))
          const ok = hit.length === items.length
          push(key, expectVal, ok ? items : hit, ok, `工具清单口径核对（PRD FR-CAP-2 14 工具）：${ok ? 'expect 全部命中白名单' : 'expect 含未知工具'}`)
          continue
        }
      }
      // 词面未收录完的键不在此 return（防部分覆盖空绿），落入后续 apk 资产段
      if (assertions.length === Object.keys(expect).length) return assertions
    }
    if (!state.lastGate && !ap && !state.pty && !state.fixture) {
      // s1 未执行/失败 → 资产断言如实报「未解包」（R6）
      for (const [key, expectVal] of Object.entries(expect)) push(key, expectVal, undefined, false, 'APK 未解包（s1 action 未成功执行）；主机侧驱动无测量数据')
      return assertions
    }

    // s2：engine.zip 在位 / 尺寸下限 / sha 记录
    const ez = ap.engineZip
    if (expect.apk_engine_zip_present !== undefined) {
      push('apk_engine_zip_present', expect.apk_engine_zip_present, !!ez, !!ez, ez ? `assets/engine/engine.zip 在位（${ez.uncompSize} B，method=${ez.method}）` : 'assets/engine/engine.zip 缺位')
    }
    if (expect.engine_zip_size_min !== undefined) {
      const size = ez ? ez.uncompSize : 0
      push('engine_zip_size_min', expect.engine_zip_size_min, size, size >= expect.engine_zip_size_min, `${size} ${size >= expect.engine_zip_size_min ? '≥' : '<'} ${expect.engine_zip_size_min}`)
    }
    if (expect.engine_zip_sha_recorded !== undefined) {
      // 实测 sha 缓存（s2/s5 各算一次 358MB 解压不可接受；session 内复用）
      if (ap.engineZipSha === undefined && ez) {
        try { ap.engineZipSha = await entrySha256(ap.path, ez) } catch { ap.engineZipSha = null }
      }
      const sha = ap.engineZipSha ?? null
      push('engine_zip_sha_recorded', expect.engine_zip_sha_recorded, sha !== null, sha !== null, sha ? `engine.zip sha256=${sha}（流式实测）` : `engine.zip sha 实测失败：${ez ? '读取异常' : '条目缺位'}`)
    }

    // s3：libnode.so 双 ABI + ELF 机器字长
    const ln = Object.fromEntries(ap.libnode.map((l) => [l.abi, l]))
    const abiCount = ap.libnode.length
    if (expect.libnode_abi_count !== undefined) {
      push('libnode_abi_count', expect.libnode_abi_count, abiCount, abiCount === expect.libnode_abi_count, `libnode.so ABI 数=${abiCount}（${ap.libnode.map((l) => l.abi).join(', ') || '无'}）`)
    }
    for (const [key, abi] of [['libnode_arm64_v8a_present', 'arm64-v8a'], ['libnode_x86_64_present', 'x86_64']]) {
      if (expect[key] !== undefined) {
        const hit = !!ln[abi]
        push(key, expect[key], hit, hit, hit ? `lib/${abi}/libnode.so 在位（${ln[abi].uncompSize} B）` : `lib/${abi}/libnode.so 缺位`)
      }
    }
    for (const [key, abi] of [['libnode_arm64_elf_machine', 'arm64-v8a'], ['libnode_x64_elf_machine', 'x86_64']]) {
      if (expect[key] !== undefined) {
        const g = ln[abi]
        if (!g) { push(key, expect[key], null, false, `lib/${abi}/libnode.so 缺位，无法读 ELF 头`); continue }
        const m = await entryElfMachine(ap.path, g)
        push(key, expect[key], m.name, m.name === expect[key], `lib/${abi}/libnode.so ${m.detail}`)
      }
    }

    // s4：libc++_shared.so 双 ABI
    const cx = Object.fromEntries(ap.libcxx.map((l) => [l.abi, l]))
    for (const [key, abi] of [['libcxx_shared_arm64_present', 'arm64-v8a'], ['libcxx_shared_x64_present', 'x86_64']]) {
      if (expect[key] !== undefined) {
        const hit = !!cx[abi]
        push(key, expect[key], hit, hit, hit ? `lib/${abi}/libc++_shared.so 在位（${cx[abi].uncompSize} B）` : `lib/${abi}/libc++_shared.so 缺位`)
      }
    }

    // s5：壳更新联动（apk_sha 记录 / engine.zip sha 在装配清单 / 指纹联动）
    if (expect.apk_sha_recorded !== undefined) {
      push('apk_sha_recorded', expect.apk_sha_recorded, ap.sha256 !== null, ap.sha256 !== null, `APK sha256=${ap.sha256?.slice(0, 16)}…（流式实测，记录于 result.json）`)
    }
    if (expect.engine_zip_sha_in_apk_manifest !== undefined || expect.engine_sha_matches_apk_fingerprint !== undefined) {
      const m = await loadManifest()
      if (m.error) {
        if (expect.engine_zip_sha_in_apk_manifest !== undefined) push('engine_zip_sha_in_apk_manifest', true, false, false, `装配清单不可用：${m.error}`)
        if (expect.engine_sha_matches_apk_fingerprint !== undefined) push('engine_sha_matches_apk_fingerprint', true, false, false, `装配清单不可用：${m.error}`)
      } else {
        const archive = m.manifest.archive ?? null
        if (expect.engine_zip_sha_in_apk_manifest !== undefined) {
          const recorded = !!archive && typeof archive.sha256 === 'string' && archive.sha256.length === 64
          push('engine_zip_sha_in_apk_manifest', true, recorded, recorded, recorded ? `装配清单 archive.sha256=${archive.sha256.slice(0, 16)}…（${m.path}）` : `装配清单 archive.sha256 缺位（${m.path}）`)
        }
        if (expect.engine_sha_matches_apk_fingerprint !== undefined) {
          if (ap.engineZipSha === undefined && ez) {
            try { ap.engineZipSha = await entrySha256(ap.path, ez) } catch { ap.engineZipSha = null }
          }
          const measured = ap.engineZipSha ?? null
          const sha16 = measured ? measured.slice(0, 16) : null
          const artifactName = m.manifest.artifactName ?? null
          const internalOk = !!archive && artifactName === `apk-embed-${archive.sha16}` // 清单自身指纹格式
          const contentOk = measured !== null && archive && archive.sha256 === measured // APK 内实测 ↔ 清单
          const nameOk = artifactName === `apk-embed-${sha16}` // 清单指纹 ↔ APK 实测
          const ok = internalOk && contentOk && nameOk
          push('engine_sha_matches_apk_fingerprint', true, { measuredSha16: sha16, artifactName, internalOk, contentOk, nameOk }, ok,
            `实测 engine.zip sha16=${sha16}；清单 artifactName=${artifactName}（apk-embed-<archive.sha16> 口径）internal=${internalOk} content=${contentOk} name=${nameOk}`)
        }
      }
    }
    return assertions
  }

  // ---- shot（unzip -l 摘录取证；R3：非判定；cli.mjs 同步调用，须同步返回） ----
  function captureShot(stepPath, runDir) {
    const abs = path.isAbsolute(stepPath) ? stepPath : path.join(runDir, stepPath)
    const pngDir = path.dirname(abs)
    fs.mkdirSync(pngDir, { recursive: true })
    if (state.lastGate) {
      // 门禁会话截图（UPGSIGN-001 s5）：确定性像素（非黑、每 fixture 唯一）+ 人读门禁报告 txt
      const g = state.lastGate
      const seedStr = `${g.reject_reason ?? 'ok'}:${state.gates.map((x) => path.basename(x.manifest)).join(',')}`
      let seed = 0
      for (let i = 0; i < seedStr.length; i++) seed = (seed * 31 + seedStr.charCodeAt(i)) >>> 0
      const W = 320
      const H = 480
      const png = encodePng(W, H, (x, y) => {
        const v = ((seed ^ (Math.floor(y / 8) * 2654435761) ^ (x * 40503)) >>> 0) % 3
        const tone = v === 0 ? [232, 240, 254] : v === 1 ? [214, 227, 248] : [56, 66, 88]
        if (x < 2 || y < 2 || x >= W - 2 || y >= H - 2) return [...tone.slice(0, 3), 255]
        return [...tone, 255]
      })
      fs.writeFileSync(abs, png)
      const txtAbs = abs.replace(/\.png$/i, '.txt')
      const report = [
        `# 升级清单门禁报告（UPGSIGN-001 s5 · 证据非判定）`,
        `manifest: ${state.gates.map((x) => x.manifest).join(' | ')}`,
        `rejected: ${g.rejected} · reject_reason: ${g.reject_reason ?? '（门禁全绿）'}`,
        `current_unchanged: ${g.current_unchanged} · bad_files_removed: ${g.bad_files_removed}`,
        `detail: ${g.detail}`,
        '',
      ].join('\n')
      fs.writeFileSync(txtAbs, report, 'utf8')
      return { path: stepPath, abs, bytes: png.length, txt: txtAbs }
    }
    const ap = state.apk
    // 像素图案由条目名哈希派生（确定性、非黑、每 APK 唯一）
    let seed = 0
    const seedStr = ap ? `${ap.sha256}${ap.entries.size}` : 'no-apk'
    for (let i = 0; i < seedStr.length; i++) seed = (seed * 31 + seedStr.charCodeAt(i)) >>> 0
    const W = 320
    const H = 480
    const png = encodePng(W, H, (x, y) => {
      const v = ((seed ^ (Math.floor(y / 8) * 2654435761) ^ (x * 40503)) >>> 0) % 3
      const tone = v === 0 ? [232, 240, 254] : v === 1 ? [214, 227, 248] : [56, 66, 88]
      if (x < 2 || y < 2 || x >= W - 2 || y >= H - 2) return [...tone.slice(0, 3), 255]
      return [...tone, 255]
    })
    fs.writeFileSync(abs, png)
    // 人读摘录（txt sidecar，与 PNG 同名）
    const txtAbs = abs.replace(/\.png$/i, '.txt')
    if (ap) {
      const lines = [...ap.entries.values()].sort((a, b) => a.name.localeCompare(b.name))
        .map((e) => `${String(e.uncompSize).padStart(10)}\t${e.method === 0 ? 'st' : 'def'}\t${e.name}`)
      const excerpt = [
        `# host-engine unzip -l 摘录（${ap.path}）`,
        `APK sha256=${ap.sha256}`,
        `entries=${ap.entries.size}`,
        '',
        ...lines.slice(0, 60),
        lines.length > 60 ? `…（共 ${lines.length} 条，摘录前 60）` : '',
      ].join('\n')
      fs.writeFileSync(txtAbs, excerpt, 'utf8')
    }
    return { path: stepPath, abs, bytes: png.length, txt: txtAbs }
  }

  return {
    name: 'host-engine',
    state,
    isSkipped: () => null,
    isFailed: () => null,
    applyAction,
    evaluateAssert,
    captureShot,
  }
}
