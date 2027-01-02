#!/usr/bin/env node
// T102-PREP · engine.zip 确定性打包、前端锚点注入与自检、engine-manifest.json、体积报告。
// 零第三方依赖，要求 Node >= 22（发布 profile 要求与 libnode 预编译清单的 node_version 一致）。
// 依据：engine/dist-payload-plan.md 定稿 v1.0 §2.3、§3.5、§5.3；入口是 ../build-engine.sh。
//
// 边界：本工具不执行 npm/pnpm install、不应用 js/patches、不生成内联产物，也不写 .installed。
// 它接收一个“已完成依赖安装/补丁/内联、尚不含前端锚点”的一次性引擎暂存树（只打包其中 node_modules/）。

import { createRequire } from 'node:module'
import {
  copyFileSync, existsSync, lstatSync, mkdirSync, readFileSync, realpathSync,
  renameSync, rmSync, writeFileSync,
} from 'node:fs'
import { constants as zlibConstants, deflateRawSync, inflateRawSync } from 'node:zlib'
import { createHash } from 'node:crypto'
import { basename, dirname, join, relative, resolve, sep } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'
import {
  appendGithubOutputs, describeFiles, distPayloadDigest, distArtifactName, HEX40_PATTERN,
  HEX64_PATTERN, isSafeRelPath, sha256Hex, sortPaths, utf8Compare, verifyDistBundle,
  walkRegularFiles,
} from './dist-payload.mjs'

const HERE = dirname(fileURLToPath(import.meta.url))
const ENGINE_DIR = resolve(HERE, '..')
const REPO_ROOT = resolve(ENGINE_DIR, '..')

const FRONTEND_NAME = '@deepseek-ai/dsh-web-frontend'
const FRONTEND_SCOPE = '@deepseek-ai'
const ANCHOR_REL = 'node_modules/@deepseek-ai/dsh-web-frontend'
const DIST_PREFIX_IN_ENGINE = `${ANCHOR_REL}/dist/`

// ---- 确定性 ZIP 常量（全部写死，不读取文件系统时间/权限/属主） --------------------------------
const SIG_LOCAL = 0x04034b50
const SIG_CENTRAL = 0x02014b50
const SIG_EOCD = 0x06054b50
const SIG_ZIP64_EOCD = 0x06064b50
const SIG_ZIP64_LOCATOR = 0x07064b50
const VERSION_NEEDED = 20
const VERSION_NEEDED_ZIP64 = 45
const VERSION_MADE_BY = (3 << 8) | 20 // UNIX, 2.0
const FLAGS_UTF8 = 0x0800
const FIXED_DOS_TIME = 0x0000
const FIXED_DOS_DATE = 0x0021 // 1980-01-01
const EXTERNAL_ATTRS_REGULAR_0644 = (0o100644 << 16) >>> 0
const U16_MAX = 0xffff
const U32_MAX = 0xffffffff
const EMPTY_BUF = Buffer.alloc(0)

const CRC_TABLE = (() => {
  const table = new Uint32Array(256)
  for (let n = 0; n < 256; n++) {
    let c = n
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1
    table[n] = c >>> 0
  }
  return table
})()

function crc32(buf) {
  let c = 0xffffffff
  for (let i = 0; i < buf.length; i++) c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8)
  return (c ^ 0xffffffff) >>> 0
}

function err(msg) {
  return new Error(msg)
}

function parseCli(argv) {
  const out = { _: [] }
  const booleans = new Set(['release', 'dry-run-fixture', 'allow-reference-dist', 'help'])
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    if (!a.startsWith('--')) { out._.push(a); continue }
    const eq = a.indexOf('=')
    if (eq >= 0) {
      const key = a.slice(2, eq)
      if (booleans.has(key)) throw err(`开关 --${key} 不接受值`)
      out[key] = a.slice(eq + 1)
      continue
    }
    const key = a.slice(2)
    if (booleans.has(key)) { out[key] = true; continue }
    if (i + 1 >= argv.length) throw err(`选项 ${a} 缺少值`)
    out[key] = argv[++i]
  }
  return out
}

const HELP = `用法（T102-PREP 打包草案；入口 engine/build-engine.sh）

  bash engine/build-engine.sh --release | --dry-run-fixture
    --engine-tree <已完成安装/补丁/内联的一次性引擎根；脚本只读其中 node_modules/ 并注入前端锚点>
    --dist-bundle <build-dsh-web-dist 下载目录：含 dist/ 与 dist-manifest.json>
    --ledger-report <dsh-upgrade-ledger 的 engine-upgrade-report.json>
    --expected-dsh-version <台账目标 dsh 版本>
    [--prebuilts <engine/prebuilts/arm64-v8a>] [--expected-abi arm64-v8a]
    [--engine-version <引擎版本；默认取引擎根 package.json 的 version>]
    [--out <输出目录；默认 OUT_DIR 或 out/engine>]
    [--expect-dist-digest <build-dsh-web-dist.outputs.dist-digest>]
    [--expect-artifact-name <build-dsh-web-dist.outputs.artifact-name>]
    [--expect-upstream-commit <锁定的 40 位上游 commit>]
    [--github-output <$GITHUB_OUTPUT>]

  --release             发布语义：要求干净上游 commit、Node 版本与预编译清单一致，
                        且必须提供 --expect-dist-digest / --expect-artifact-name / --expect-upstream-commit。
  --dry-run-fixture     本机干跑：产物标注 releaseEligible=false / profile=dry-run-fixture，不可发布。
  --allow-reference-dist 仅干跑：允许 dist-manifest.upstreamCommit 为 s1a-worktree-dirty-<hex> 参考标签。

输出（<out>/）：engine.zip、engine-manifest.json、engine.sha256、engine-size-report.json、engine-size-report.md。
任何校验失败均不留下本次 engine.zip。`

// ---- 确定性 ZIP 写入 --------------------------------------------------------------------------

function packZip(entries) {
  if (entries.length === 0) throw err('拒绝打包空载荷')
  const locals = []
  const centrals = []
  const perEntry = []
  let offset = 0
  const zip64Count = entries.length > U16_MAX
  let zip64Active = zip64Count
  for (const entry of entries) {
    const nameBuf = Buffer.from(entry.path, 'utf8')
    if (nameBuf.length === 0 || nameBuf.length > U16_MAX) throw err(`路径名长度非法：${entry.path}`)
    if (entry.data.length > U32_MAX) throw err(`文件超过 4 GiB（草案未实现 ZIP64）：${entry.path}`)
    const deflated = deflateRawSync(entry.data, {
      level: 9, memLevel: 8, windowBits: 15, strategy: zlibConstants.Z_DEFAULT_STRATEGY,
    })
    const useDeflate = deflated.length < entry.data.length
    const method = useDeflate ? 8 : 0
    const body = useDeflate ? deflated : entry.data
    const crc = crc32(entry.data)
    const csize = body.length
    const usize = entry.data.length

    // ZIP64：单值超 32 位时写 extra 并置 0xFFFFFFFF 占位；条目数超 65535 时整卷启用 ZIP64 EOCD
    const sizeZip64 = usize > U32_MAX || csize > U32_MAX
    const offsetZip64 = offset > U32_MAX
    const versionNeeded = zip64Active || sizeZip64 || offsetZip64 ? VERSION_NEEDED_ZIP64 : VERSION_NEEDED

    let localExtra = null
    if (sizeZip64) {
      localExtra = Buffer.alloc(20)
      localExtra.writeUInt16LE(0x0001, 0)
      localExtra.writeUInt16LE(16, 2)
      localExtra.writeBigUInt64LE(BigInt(usize), 4)
      localExtra.writeBigUInt64LE(BigInt(csize), 12)
    }
    const local = Buffer.alloc(30)
    local.writeUInt32LE(SIG_LOCAL, 0)
    local.writeUInt16LE(versionNeeded, 4)
    local.writeUInt16LE(FLAGS_UTF8, 6)
    local.writeUInt16LE(method, 8)
    local.writeUInt16LE(FIXED_DOS_TIME, 10)
    local.writeUInt16LE(FIXED_DOS_DATE, 12)
    local.writeUInt32LE(crc, 14)
    local.writeUInt32LE(sizeZip64 ? 0xFFFFFFFF : csize, 18)
    local.writeUInt32LE(sizeZip64 ? 0xFFFFFFFF : usize, 22)
    local.writeUInt16LE(nameBuf.length, 26)
    local.writeUInt16LE(localExtra ? localExtra.length : 0, 28)
    const record = Buffer.concat([local, nameBuf, localExtra || EMPTY_BUF, body])
    if (record.length >= U32_MAX) throw err(`单条记录超过 4 GiB：${entry.path}`)

    const cExtraLen = (sizeZip64 || offsetZip64) ? 32 : 0
    const central = Buffer.alloc(46 + cExtraLen)
    central.writeUInt32LE(SIG_CENTRAL, 0)
    central.writeUInt16LE(VERSION_MADE_BY, 4)
    central.writeUInt16LE(versionNeeded, 6)
    central.writeUInt16LE(FLAGS_UTF8, 8)
    central.writeUInt16LE(method, 10)
    central.writeUInt16LE(FIXED_DOS_TIME, 12)
    central.writeUInt16LE(FIXED_DOS_DATE, 14)
    central.writeUInt32LE(crc, 16)
    central.writeUInt32LE(sizeZip64 ? 0xFFFFFFFF : csize, 20)
    central.writeUInt32LE(sizeZip64 ? 0xFFFFFFFF : usize, 24)
    central.writeUInt16LE(nameBuf.length, 28)
    central.writeUInt16LE(cExtraLen, 30) // extra
    central.writeUInt16LE(0, 32) // comment
    central.writeUInt16LE(0, 34) // disk start
    central.writeUInt16LE(0, 36) // internal attrs
    central.writeUInt32LE(EXTERNAL_ATTRS_REGULAR_0644, 38)
    central.writeUInt32LE(offsetZip64 ? 0xFFFFFFFF : offset, 42)
    if (cExtraLen) {
      central.writeUInt16LE(0x0001, 46)
      central.writeUInt16LE(24, 48)
      central.writeBigUInt64LE(BigInt(usize), 50)
      central.writeBigUInt64LE(BigInt(csize), 58)
      central.writeBigUInt64LE(BigInt(offset), 66)
    }
    const centralRecord = Buffer.concat([central, nameBuf])

    locals.push(record)
    centrals.push(centralRecord)
    perEntry.push({
      path: entry.path, rawBytes: usize, compressedBytes: csize, method, crc,
      recordBytes: record.length, localOffset: offset,
    })
    if (sizeZip64 || offsetZip64) zip64Active = true
    offset += record.length
  }
  const cdOffset = offset
  const cdSize = centrals.reduce((n, b) => n + b.length, 0)
  const zip64EOCD = zip64Active || cdOffset > U32_MAX || cdSize > U32_MAX

  const eocd = Buffer.alloc(22)
  eocd.writeUInt32LE(SIG_EOCD, 0)
  eocd.writeUInt16LE(0, 4) // this disk
  eocd.writeUInt16LE(0, 6) // disk with central directory
  eocd.writeUInt16LE(zip64Count ? 0xFFFF : entries.length, 8)
  eocd.writeUInt16LE(zip64Count ? 0xFFFF : entries.length, 10)
  eocd.writeUInt32LE(cdSize > U32_MAX ? 0xFFFFFFFF : cdSize, 12)
  eocd.writeUInt32LE(cdOffset > U32_MAX ? 0xFFFFFFFF : cdOffset, 16)
  eocd.writeUInt16LE(0, 20)

  let zip64Tail = EMPTY_BUF
  if (zip64EOCD) {
    const record = Buffer.alloc(56)
    record.writeUInt32LE(SIG_ZIP64_EOCD, 0)
    record.writeBigUInt64LE(BigInt(44), 4) // size of ZIP64 EOCD record
    record.writeUInt16LE(VERSION_MADE_BY, 12)
    record.writeUInt16LE(VERSION_NEEDED_ZIP64, 14)
    record.writeUInt32LE(0, 16) // this disk
    record.writeUInt32LE(0, 18) // disk with central directory
    record.writeBigUInt64LE(BigInt(entries.length), 24) // entries this disk
    record.writeBigUInt64LE(BigInt(entries.length), 32) // entries total
    record.writeBigUInt64LE(BigInt(cdSize), 40) // central directory size
    record.writeBigUInt64LE(BigInt(cdOffset), 48) // central directory offset
    const locator = Buffer.alloc(20)
    locator.writeUInt32LE(SIG_ZIP64_LOCATOR, 0)
    locator.writeUInt32LE(0, 4) // disk with ZIP64 EOCD
    locator.writeBigUInt64LE(BigInt(cdOffset + cdSize), 8) // ZIP64 EOCD record offset
    locator.writeUInt32LE(1, 16) // total disks
    zip64Tail = Buffer.concat([record, locator])
  }

  return {
    buffer: Buffer.concat([...locals, ...centrals, zip64Tail, eocd]),
    perEntry,
    localBytes: cdOffset,
    centralBytes: cdSize,
    eocdBytes: 22 + zip64Tail.length,
    zip64: zip64EOCD,
  }
}

/** 解析 extra 里的 ZIP64 扩展字段（0x0001）；返回 {usize, csize, offset} 覆盖值（仅含出现过的字段）。 */
function parseZip64Extra(buf, extraStart, extraLen, hasOffset) {
  const out = {}
  let p = extraStart
  const end = extraStart + extraLen
  while (p + 4 <= end) {
    const id = buf.readUInt16LE(p)
    const size = buf.readUInt16LE(p + 2)
    if (id === 0x0001) {
      let q = p + 4
      if (q + 8 <= end) { out.usize = Number(buf.readBigUInt64LE(q)); q += 8 }
      if (q + 8 <= end) { out.csize = Number(buf.readBigUInt64LE(q)); q += 8 }
      if (hasOffset && q + 8 <= end) { out.offset = Number(buf.readBigUInt64LE(q)); q += 8 }
      break
    }
    p += 4 + size
  }
  return out
}

function verifyZipBuffer(buf, entries) {
  if (buf.length < 22) throw err('zip 自检：文件过短')
  let eocdAt = -1
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 22 - 0xffff); i--) {
    if (buf.readUInt32LE(i) === SIG_EOCD && i + 22 + buf.readUInt16LE(i + 20) === buf.length) {
      eocdAt = i
      break
    }
  }
  if (eocdAt < 0) throw err('zip 自检：找不到 EOCD')
  if (buf.readUInt16LE(eocdAt + 4) !== 0 || buf.readUInt16LE(eocdAt + 6) !== 0) throw err('zip 自检：不支持分卷')
  let count = buf.readUInt16LE(eocdAt + 10)
  const cdSize0 = buf.readUInt32LE(eocdAt + 12)
  const cdOffset0 = buf.readUInt32LE(eocdAt + 16)
  if (buf.readUInt16LE(eocdAt + 20) !== 0) throw err('zip 自检：不应有归档注释')
  let zip64 = false
  let recAt = -1
  let cdSize = cdSize0
  let cdOffset = cdOffset0
  if (count === 0xFFFF || cdSize0 === 0xFFFFFFFF || cdOffset0 === 0xFFFFFFFF) {
    zip64 = true
    if (eocdAt < 20 + 56 + 20) throw err('zip 自检：ZIP64 尾部过短')
    const locAt = eocdAt - 20
    if (buf.readUInt32LE(locAt) !== SIG_ZIP64_LOCATOR) throw err('zip 自检：找不到 ZIP64 EOCD locator')
    if (buf.readUInt32LE(locAt + 4) !== 0 || buf.readUInt32LE(locAt + 16) !== 1) throw err('zip 自检：ZIP64 locator 分卷字段非法')
    recAt = Number(buf.readBigUInt64LE(locAt + 8))
    if (recAt < 0 || recAt + 56 > locAt) throw err('zip 自检：ZIP64 EOCD record 位置非法')
    if (buf.readUInt32LE(recAt) !== SIG_ZIP64_EOCD) throw err('zip 自检：ZIP64 EOCD record 签名不符')
    count = Number(buf.readBigUInt64LE(recAt + 32))
    cdSize = Number(buf.readBigUInt64LE(recAt + 40))
    cdOffset = Number(buf.readBigUInt64LE(recAt + 48))
  } else {
    if (buf.readUInt16LE(eocdAt + 8) !== count) throw err('zip 自检：条目计数不一致')
  }
  if (cdOffset + cdSize !== (zip64 ? recAt : eocdAt)) throw err('zip 自检：中央目录边界不符')
  if (count !== entries.length) throw err(`zip 自检：条目数 ${count} ≠ 期望 ${entries.length}`)

  const cdEnd = zip64 ? recAt : eocdAt
  let pos = cdOffset
  let localCursor = 0
  let prevName = null
  let rawTotal = 0
  for (let i = 0; i < count; i++) {
    if (pos + 46 > cdEnd || buf.readUInt32LE(pos) !== SIG_CENTRAL) throw err(`zip 自检：第 ${i} 条中央目录缺失`)
    const madeBy = buf.readUInt16LE(pos + 4)
    const needed = buf.readUInt16LE(pos + 6)
    const flags = buf.readUInt16LE(pos + 8)
    const method = buf.readUInt16LE(pos + 10)
    const mtime = buf.readUInt16LE(pos + 12)
    const mdate = buf.readUInt16LE(pos + 14)
    const crc = buf.readUInt32LE(pos + 16)
    let csize = buf.readUInt32LE(pos + 20)
    let usize = buf.readUInt32LE(pos + 24)
    const nameLen = buf.readUInt16LE(pos + 28)
    const extraLen = buf.readUInt16LE(pos + 30)
    const commentLen = buf.readUInt16LE(pos + 32)
    const diskStart = buf.readUInt16LE(pos + 34)
    const internal = buf.readUInt16LE(pos + 36)
    const external = buf.readUInt32LE(pos + 38)
    let localOffset = buf.readUInt32LE(pos + 42)
    const name = buf.subarray(pos + 46, pos + 46 + nameLen).toString('utf8')
    const z64c = parseZip64Extra(buf, pos + 46 + nameLen, extraLen, true)
    if (z64c.usize !== undefined) usize = z64c.usize
    if (z64c.csize !== undefined) csize = z64c.csize
    if (z64c.offset !== undefined) localOffset = z64c.offset
    pos += 46 + nameLen + extraLen + commentLen
    if (madeBy !== VERSION_MADE_BY || (needed !== VERSION_NEEDED && needed !== VERSION_NEEDED_ZIP64)) throw err(`zip 自检：${name} 版本字段不符`)
    if (flags !== FLAGS_UTF8 || mtime !== FIXED_DOS_TIME || mdate !== FIXED_DOS_DATE) {
      throw err(`zip 自检：${name} flags/时间戳不是固定值`)
    }
    if (method !== 0 && method !== 8) throw err(`zip 自检：${name} 压缩方法 ${method} 非法`)
    if ((extraLen !== 0 && extraLen !== 32) || commentLen !== 0 || diskStart !== 0 || internal !== 0) throw err(`zip 自检：${name} 含未固定字段`)
    if (external !== EXTERNAL_ATTRS_REGULAR_0644) throw err(`zip 自检：${name} 外部属性不是固定 0100644`)
    if (prevName !== null && utf8Compare(prevName, name) >= 0) throw err(`zip 自检：条目顺序不是 UTF-8 严格升序（${prevName} → ${name}）`)
    if (localOffset !== localCursor) throw err(`zip 自检：${name} local header 偏移不连续`)
    prevName = name

    if (localOffset + 30 > cdEnd || buf.readUInt32LE(localOffset) !== SIG_LOCAL) throw err(`zip 自检：${name} local header 缺失`)
    const lNeeded = buf.readUInt16LE(localOffset + 4)
    const lFlags = buf.readUInt16LE(localOffset + 6)
    const lMethod = buf.readUInt16LE(localOffset + 8)
    const lTime = buf.readUInt16LE(localOffset + 10)
    const lDate = buf.readUInt16LE(localOffset + 12)
    const lCrc = buf.readUInt32LE(localOffset + 14)
    const lNameLen = buf.readUInt16LE(localOffset + 26)
    const lExtraLen = buf.readUInt16LE(localOffset + 28)
    const lName = buf.subarray(localOffset + 30, localOffset + 30 + lNameLen).toString('utf8')
    const z64l = parseZip64Extra(buf, localOffset + 30 + lNameLen, lExtraLen, false)
    let lCsize = buf.readUInt32LE(localOffset + 18)
    let lUsize = buf.readUInt32LE(localOffset + 22)
    if (z64l.usize !== undefined) lUsize = z64l.usize
    if (z64l.csize !== undefined) lCsize = z64l.csize
    if (lNeeded !== needed || lFlags !== flags || lMethod !== method || lTime !== mtime || lDate !== mdate
      || lCrc !== crc || lCsize !== csize || lUsize !== usize || lNameLen !== nameLen || (lExtraLen !== 0 && lExtraLen !== 20)
      || lName !== name) {
      throw err(`zip 自检：${name} local header 与中央目录不一致`)
    }
    const dataStart = localOffset + 30 + lNameLen + lExtraLen
    if (dataStart + csize > cdEnd) throw err(`zip 自检：${name} 数据越界`)
    const body = buf.subarray(dataStart, dataStart + csize)
    let raw
    try {
      raw = method === 8 ? inflateRawSync(body) : body
    } catch (e) {
      throw err(`zip 自检：${name} 解压失败：${e.message}`)
    }
    if (raw.length !== usize) throw err(`zip 自检：${name} 解压长度 ${raw.length} ≠ ${usize}`)
    if (crc32(raw) !== crc) throw err(`zip 自检：${name} CRC32 不符`)
    if (method === 8 && csize >= usize) throw err(`zip 自检：${name} deflate 未变小仍被压缩`)
    if (method === 0 && csize !== usize) throw err(`zip 自检：${name} store 长度不符`)
    const expected = entries[i]
    if (name !== expected.path) throw err(`zip 自检：第 ${i} 条名称 ${name} ≠ 期望 ${expected.path}`)
    if (usize !== expected.data.length || sha256Hex(raw) !== sha256Hex(expected.data)) {
      throw err(`zip 自检：${name} 解压内容与源文件不一致`)
    }
    rawTotal += usize
    localCursor = dataStart + csize
  }
  if (pos !== cdEnd) throw err('zip 自检：中央目录长度与记录不符')
  if (localCursor !== cdOffset) throw err('zip 自检：local records 与中央目录之间存在缝隙')
  return { rawTotal, localBytes: cdOffset, centralBytes: cdSize, entries: count, zip64 }
}

// ---- 输入校验 --------------------------------------------------------------------------------

function readJsonFile(file, label) {
  if (!existsSync(file)) throw err(`${label}: 文件不存在 ${file}`)
  try {
    return { value: JSON.parse(readFileSync(file, 'utf8')), raw: readFileSync(file) }
  } catch (e) {
    throw err(`${label}: 不是合法 JSON（${file}）：${e.message}`)
  }
}

function checkVersionLabel(value, label) {
  if (typeof value !== 'string' || !/^[0-9A-Za-z][0-9A-Za-z.+_-]*$/.test(value)) {
    throw err(`${label}: 版本号非法或缺失：${JSON.stringify(value)}`)
  }
  return value
}

function verifyLedgerReport(file, expectedVersion) {
  const { value: rep } = readJsonFile(file, '台账报告')
  if (rep === null || typeof rep !== 'object') throw err('台账报告：顶层不是对象')
  if (rep.ok !== true) throw err(`台账报告 ok=${JSON.stringify(rep.ok)}：台账门未通过，禁止出包`)
  if (rep.candidate !== expectedVersion) {
    throw err(`台账报告 candidate=${JSON.stringify(rep.candidate)} ≠ 期望 dsh 版本 ${expectedVersion}`)
  }
  const broken = Array.isArray(rep.patches) ? rep.patches.filter((p) => p.verdict === 'BROKEN').map((p) => p.name) : []
  if (broken.length) throw err(`台账报告仍含 BROKEN 补丁：${broken.join(', ')}`)
  return { candidate: rep.candidate, base: rep.base ?? null, ok: true }
}

function verifyPrebuilts(dir, expectedAbi, release) {
  const abs = resolve(dir)
  if (!existsSync(abs)) throw err(`libnode 预编译目录不存在：${abs}`)
  if (basename(abs) !== expectedAbi) throw err(`预编译目录名 ${basename(abs)} ≠ 期望 ABI ${expectedAbi}`)
  const { value: sums } = readJsonFile(join(abs, 'SHA256SUMS.json'), 'libnode SHA256SUMS.json')
  if (sums.abi !== expectedAbi) throw err(`SHA256SUMS.json abi=${sums.abi} ≠ ${expectedAbi}`)
  if (typeof sums.node_version !== 'string' || !/^v\d+\.\d+\.\d+/.test(sums.node_version)) {
    throw err(`SHA256SUMS.json node_version 非法：${JSON.stringify(sums.node_version)}`)
  }
  if (typeof sums.node_commit !== 'string' || !HEX40_PATTERN.test(sums.node_commit)) {
    throw err('SHA256SUMS.json node_commit 不是 40 位小写 hex')
  }
  if (release && process.version !== sums.node_version) {
    throw err(`release profile 要求打包运行时与 libnode 清单的 Node 一致：清单 ${sums.node_version}，当前 ${process.version}`)
  }
  if (!Array.isArray(sums.files) || sums.files.length === 0) throw err('SHA256SUMS.json files[] 为空')
  const listed = new Map()
  for (const f of sums.files) {
    if (!f || typeof f !== 'object' || !isSafeRelPath(f.path) || f.path === 'SHA256SUMS.json') {
      throw err(`SHA256SUMS.json 条目 path 非法：${JSON.stringify(f?.path)}`)
    }
    if (listed.has(f.path)) throw err(`SHA256SUMS.json 条目重复：${f.path}`)
    if (!Number.isSafeInteger(f.bytes) || f.bytes < 0) throw err(`SHA256SUMS.json ${f.path} bytes 非法`)
    if (typeof f.sha256 !== 'string' || !HEX64_PATTERN.test(f.sha256)) throw err(`SHA256SUMS.json ${f.path} sha256 非法`)
    listed.set(f.path, f)
  }
  const actual = walkRegularFiles(abs, 'prebuilts').filter((p) => p !== 'SHA256SUMS.json')
  const missing = [...listed.keys()].filter((p) => !actual.includes(p))
  const extra = actual.filter((p) => !listed.has(p))
  if (missing.length || extra.length) {
    throw err(`prebuilts 实际文件集合与 SHA256SUMS.json 不符：缺少 [${missing.join(', ')}]；多出 [${extra.join(', ')}]`)
  }
  const verified = []
  for (const rel of sortPaths([...listed.keys()])) {
    const f = listed.get(rel)
    const st = lstatSync(join(abs, ...rel.split('/')))
    if (st.size !== f.bytes) throw err(`prebuilts: ${rel} 实际 ${st.size} B ≠ 清单 ${f.bytes} B`)
    const sha = sha256Hex(readFileSync(join(abs, ...rel.split('/'))))
    if (sha !== f.sha256) throw err(`prebuilts: ${rel} 实际 sha256=${sha} ≠ 清单 ${f.sha256}`)
    verified.push({ path: rel, bytes: f.bytes, sha256: f.sha256 })
  }
  const canonicalListing = verified.map((f) => `${f.sha256}  ${f.bytes}  ${f.path}\n`).join('')
  const libnode = verified.find((f) => f.path === 'libnode.so')
  if (!libnode) throw err('prebuilts: SHA256SUMS.json 未登记 libnode.so')
  const toc = verified.find((f) => f.path === 'libnode.so.TOC')
  if (!toc) throw err('prebuilts: SHA256SUMS.json 未登记 libnode.so.TOC')
  return {
    abi: sums.abi, nodeVersion: sums.node_version, nodeCommit: sums.node_commit,
    libnode: { sha256: libnode.sha256, bytes: libnode.bytes },
    toc: { sha256: toc.sha256, bytes: toc.bytes },
    listedFiles: verified.length,
    listedBytes: verified.reduce((n, f) => n + f.bytes, 0),
    prebuiltDigest: sha256Hex(Buffer.from(canonicalListing, 'utf8')),
    canonicalListing,
  }
}

// ---- 锚点注入与自检 --------------------------------------------------------------------------

function desiredStub(dshVersion) {
  return {
    name: FRONTEND_NAME,
    version: dshVersion,
    type: 'module',
    exports: {
      './dist/*': './dist/*',
      './package.json': './package.json',
    },
  }
}

function injectedDistFiles(manifestFiles) {
  return manifestFiles.map((f) => ({
    path: `${DIST_PREFIX_IN_ENGINE}${f.path}`, bytes: f.bytes, sha256: f.sha256, distRel: f.path,
  }))
}

/**
 * §3.5 注入：在最后一次包管理器安装之后，把最小 package.json 与 dist 写成引擎根下的真实包目录。
 * 幂等：若锚点已存在且逐字节等于本次期望则复用；若内容不同则拒绝覆盖（绝不覆盖上游或他人包）。
 */
function injectFrontendAnchor(engineRoot, distDir, distManifest) {
  const scopeDir = join(engineRoot, 'node_modules', ...FRONTEND_SCOPE.split('/'))
  if (!existsSync(scopeDir)) throw err(`引擎树缺少 ${join('node_modules', FRONTEND_SCOPE)}，不是完整的 npm 树`)
  const scopeStat = lstatSync(scopeDir)
  if (scopeStat.isSymbolicLink() || !scopeStat.isDirectory()) throw err(`${scopeDir} 不是普通目录（拒绝注入）`)
  const anchor = join(scopeDir, 'dsh-web-frontend')
  const tmp = join(scopeDir, '.dsh-web-frontend.injecting')
  const stubText = `${JSON.stringify(desiredStub(distManifest.dshVersion), null, 2)}\n`
  const expected = [{ path: 'package.json', bytes: Buffer.byteLength(stubText), sha256: sha256Hex(Buffer.from(stubText, 'utf8')) }]
    .concat(distManifest.files.map((f) => ({ path: `dist/${f.path}`, bytes: f.bytes, sha256: f.sha256 })))
    .sort((a, b) => utf8Compare(a.path, b.path))

  const matchesExpected = (dir) => {
    const actual = walkRegularFiles(dir, '已存在的锚点目录')
    if (actual.length !== expected.length || actual.some((p, i) => p !== expected[i].path)) return false
    for (const e of expected) {
      const abs = join(dir, ...e.path.split('/'))
      if (lstatSync(abs).size !== e.bytes || sha256Hex(readFileSync(abs)) !== e.sha256) return false
    }
    return true
  }

  if (existsSync(anchor) || lstatSyncSafe(anchor)) {
    const st = lstatSyncSafe(anchor)
    if (!st || st.isSymbolicLink() || !st.isDirectory()) throw err(`锚点路径已存在但不是普通目录：${anchor}`)
    if (!matchesExpected(anchor)) {
      throw err(`锚点 ${ANCHOR_REL} 已存在且内容与本次期望不同：拒绝覆盖（上游 tarball 不应携带该包；请检查暂存树）`)
    }
    if (lstatSyncSafe(tmp)) rmSync(tmp, { recursive: true, force: true })
    console.log(`[engine-pack] 锚点已存在且与期望逐字节一致，幂等复用：${ANCHOR_REL}`)
    return { injected: false, anchor, stubText }
  }

  if (lstatSyncSafe(tmp)) rmSync(tmp, { recursive: true, force: true }) // 只清理本工具保留的临时名
  try {
    mkdirSync(join(tmp, 'dist'), { recursive: true })
    writeFileSync(join(tmp, 'package.json'), stubText, 'utf8')
    for (const f of distManifest.files) {
      const dest = join(tmp, 'dist', ...f.path.split('/'))
      mkdirSync(dirname(dest), { recursive: true })
      copyFileSync(join(distDir, ...f.path.split('/')), dest)
    }
    if (!matchesExpected(tmp)) throw err('注入暂存目录与期望不一致（复制损坏？）')
    renameSync(tmp, anchor)
  } catch (e) {
    rmSync(tmp, { recursive: true, force: true })
    throw e
  }
  return { injected: true, anchor, stubText }
}

function lstatSyncSafe(p) {
  try {
    return lstatSync(p)
  } catch {
    return null
  }
}

/** 在组装后的引擎树上做 §3.5 静态自检；不启动引擎、不 import 上游实现。 */
function verifyAnchorAndDist(engineRoot, expectedDshVersion, distManifest, stubText) {
  const realRoot = realpathSync(engineRoot)
  const webAppDir = join(realRoot, 'node_modules', '@deepseek-ai', 'dsh-web-app', 'lib')
  const libStat = lstatSyncSafe(webAppDir)
  if (!libStat || libStat.isSymbolicLink() || !libStat.isDirectory()) {
    throw err(`锚点自检：缺少 ${join('node_modules', '@deepseek-ai', 'dsh-web-app', 'lib')} 目录，无法按上游解析方式验证`)
  }
  const anchorDir = join(realRoot, ...ANCHOR_REL.split('/'))
  const anchorStat = lstatSyncSafe(anchorDir)
  if (!anchorStat || anchorStat.isSymbolicLink() || !anchorStat.isDirectory()) throw err(`锚点自检：${ANCHOR_REL} 不是普通目录`)
  const realAnchorDir = realpathSync(anchorDir)

  // 与上游 resolveDistIndex() 同一调用方式：从 dsh-web-app/lib 下的模块出发用 require.resolve 找包清单。
  const requireFromWebApp = createRequire(join(webAppDir, 'index.js'))
  let resolved
  try {
    resolved = requireFromWebApp.resolve(`${FRONTEND_NAME}/package.json`)
  } catch (e) {
    throw err(`锚点自检：从 dsh-web-app/lib 无法解析 ${FRONTEND_NAME}/package.json：${e.code ?? ''} ${e.message}`)
  }
  const expectedResolved = join(realAnchorDir, 'package.json')
  if (resolved !== expectedResolved) {
    throw err(`锚点自检：解析到 ${resolved}，不在本引擎锚点 ${expectedResolved}（可能被更近的 node_modules 遮蔽）`)
  }
  const relToRoot = relative(realRoot, resolved)
  if (relToRoot.startsWith('..') || relToRoot.startsWith(sep) || relToRoot.includes(':')) {
    throw err(`锚点自检：解析结果逃出引擎根：${resolved}`)
  }
  const distIndex = join(dirname(resolved), 'dist', 'index.html')
  if (!existsSync(distIndex)) throw err(`锚点自检：${distIndex} 不存在`)

  let resolvedText
  try {
    resolvedText = readFileSync(resolved, 'utf8')
  } catch (e) {
    throw err(`锚点自检：无法读取解析到的包清单：${e.message}`)
  }
  let stub
  try {
    stub = JSON.parse(resolvedText)
  } catch (e) {
    throw err(`锚点自检：注入的 package.json 不是合法 JSON：${e.message}`)
  }
  if (resolvedText !== stubText) throw err('锚点自检：解析到的 package.json 与期望最小清单不逐字节一致')
  if (stub.name !== FRONTEND_NAME || stub.type !== 'module') throw err('锚点自检：name/type 不符')
  if (stub.exports?.['./package.json'] !== './package.json' || stub.exports?.['./dist/*'] !== './dist/*') {
    throw err('锚点自检：exports 缺少 "./dist/*" 或 "./package.json"（上游 resolveDistIndex 会 ERR_PACKAGE_PATH_NOT_EXPORTED）')
  }
  if (stub.version !== expectedDshVersion) {
    throw err(`锚点自检：stub.version=${stub.version} ≠ 台账目标/引擎 dsh 版本 ${expectedDshVersion}`)
  }
  if (stub.version !== distManifest.dshVersion) {
    throw err(`锚点自检：stub.version=${stub.version} ≠ dist-manifest.dshVersion=${distManifest.dshVersion}`)
  }

  // 注入后的 dist/ 逐文件复核：无排除面，文件集合/字节/哈希 == dist-manifest.json。
  const actualDistRoot = join(realAnchorDir, 'dist')
  const actual = describeFiles(actualDistRoot, walkRegularFiles(actualDistRoot, '锚点 dist'), '锚点 dist')
  const expectedFiles = distManifest.files.map((f) => ({ path: f.path, bytes: f.bytes, sha256: f.sha256 }))
  if (actual.length !== expectedFiles.length || JSON.stringify(actual) !== JSON.stringify(expectedFiles)) {
    throw err('锚点自检：注入后的 dist/ 文件集合或逐文件摘要与 dist-manifest.json 不符')
  }
  return { resolved, webAppDir, anchorDir: realAnchorDir, distIndex }
}

// ---- 体积报告 --------------------------------------------------------------------------------

function fmtInt(n) {
  return String(n).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
}

function fmtMiB(n) {
  return `${(n / 1048576).toFixed(2)} MiB`
}

function round(n, digits) {
  const p = 10 ** digits
  return Math.round(n * p) / p
}

function packageNameOf(zipPath) {
  const rest = zipPath.slice('node_modules/'.length)
  const segs = rest.split('/')
  if (segs[0].startsWith('.') && segs.length === 1) return `(node_modules 元数据) ${segs[0]}`
  if (segs[0].startsWith('@')) return segs.length >= 2 ? `${segs[0]}/${segs[1]}` : segs[0]
  return segs[0]
}

function summarizeSlice(list) {
  return {
    files: list.length,
    rawBytes: list.reduce((n, e) => n + e.rawBytes, 0),
    compressedBytes: list.reduce((n, e) => n + e.compressedBytes, 0),
    recordBytes: list.reduce((n, e) => n + e.recordBytes, 0),
  }
}

function buildSizeReport(manifest, zip, perEntry) {
  const archiveBytes = zip.buffer.length
  const rawTotal = perEntry.reduce((n, e) => n + e.rawBytes, 0)
  const distEntries = perEntry.filter((e) => e.path.startsWith(DIST_PREFIX_IN_ENGINE))
  const otherEntries = perEntry.filter((e) => !e.path.startsWith(DIST_PREFIX_IN_ENGINE))
  const pg = new Map()
  for (const e of perEntry) {
    const name = packageNameOf(e.path)
    const cur = pg.get(name) ?? { name, files: 0, rawBytes: 0, compressedBytes: 0, recordBytes: 0 }
    cur.files += 1
    cur.rawBytes += e.rawBytes
    cur.compressedBytes += e.compressedBytes
    cur.recordBytes += e.recordBytes
    pg.set(name, cur)
  }
  const packages = [...pg.values()].sort((a, b) => b.recordBytes - a.recordBytes || utf8Compare(a.name, b.name))
  const deflateCount = perEntry.filter((e) => e.method === 8).length
  return {
    schemaVersion: 1,
    kind: 'engine-size-report',
    profile: manifest.profile,
    releaseEligible: manifest.releaseEligible,
    engineVersion: manifest.engineVersion,
    dshVersion: manifest.dshVersion,
    abi: manifest.abi,
    engineSha16: manifest.engineSha16,
    artifact: { name: 'engine.zip', bytes: archiveBytes, sha256: manifest.archive.sha256 },
    payload: { files: perEntry.length, bytes: rawTotal, digest: manifest.payload.digest },
    compression: {
      method: 'zip deflate (zlib level 9, memLevel 8, windowBits 15)；单文件 deflate 不变小时改用 store',
      archiveBytes,
      savedBytes: rawTotal - archiveBytes,
      ratio: round(archiveBytes / rawTotal, 4),
      savedPercent: round((1 - archiveBytes / rawTotal) * 100, 2),
    },
    layout: {
      localRecordsBytes: zip.localBytes,
      centralDirectoryBytes: zip.centralBytes,
      eocdBytes: zip.eocdBytes,
      deflateEntries: deflateCount,
      storeEntries: perEntry.length - deflateCount,
    },
    slices: {
      frontendDist: {
        note: '注入的前端发布载荷（zip 内路径 node_modules/@deepseek-ai/dsh-web-frontend/dist/**）；不含 stub package.json',
        ...summarizeSlice(distEntries),
      },
      other: { note: '引擎其余 node_modules 文件，含注入的 stub package.json', ...summarizeSlice(otherEntries) },
    },
    packages,
  }
}

function renderSizeMarkdown(r, manifest) {
  const L = []
  L.push('# engine.zip 体积报告（T102-PREP 草案）')
  L.push('')
  if (!r.releaseEligible) {
    L.push('> ⚠️ 本机干跑试跑件（dry-run-fixture）：引擎树为合成夹具，前端为 S-1a 参考载荷；**不是发布件，不可用于真机验收**。')
    L.push('')
  }
  L.push(`- profile：\`${r.profile}\` · releaseEligible：\`${r.releaseEligible}\` · 由 \`engine/build-engine.sh\` 生成（无时间戳，可复现）`)
  L.push('')
  L.push('## 摘要')
  L.push('')
  L.push('| 指标 | 值 |')
  L.push('| --- | --- |')
  L.push(`| engine.zip sha256 | \`${r.artifact.sha256}\` |`)
  L.push(`| engine.zip 字节 | ${fmtInt(r.artifact.bytes)} B（${fmtMiB(r.artifact.bytes)}） |`)
  L.push(`| 载荷文件 / 原始字节 | ${fmtInt(r.payload.files)} 个 / ${fmtInt(r.payload.bytes)} B（${fmtMiB(r.payload.bytes)}） |`)
  L.push(`| 相对原始字节节省 | ${fmtInt(r.compression.savedBytes)} B（${r.compression.savedPercent}%）；归档/原始 = ${r.compression.ratio} |`)
  L.push(`| payload 清单摘要 | \`${r.payload.digest}\` |`)
  L.push(`| 引擎指纹（sha16 / ABI） | \`${r.engineSha16}\` / \`${r.abi}\` |`)
  L.push(`| 版本（engineVersion / dshVersion / Node） | \`${r.engineVersion}\` / \`${r.dshVersion}\` / \`${manifest.nodeVersion}\` |`)
  L.push('')
  L.push('## 归档布局（字节）')
  L.push('')
  L.push('| 部分 | 字节 | 说明 |')
  L.push('| --- | ---: | --- |')
  L.push(`| local records | ${fmtInt(r.layout.localRecordsBytes)} | 每条 = 30 B local header + 路径名 + 压缩数据 |`)
  L.push(`| central directory | ${fmtInt(r.layout.centralDirectoryBytes)} | 每条 = 46 B 固定头 + 路径名 |`)
  L.push(`| EOCD + ZIP64 尾部 | ${fmtInt(r.layout.eocdBytes)} | EOCD 22 B；ZIP64 时另加 record 56 B + locator 20 B |`)
  L.push(`| 合计 engine.zip | ${fmtInt(r.artifact.bytes)} | deflate ${r.layout.deflateEntries} 条 / store ${r.layout.storeEntries} 条 |`)
  L.push('')
  L.push('## 切片')
  L.push('')
  L.push('| 切片 | 文件 | 原始字节 | 压缩数据流字节 | 写入 archive 的 record 字节 |')
  L.push('| --- | ---: | ---: | ---: | ---: |')
  for (const [key, label] of [['frontendDist', '前端 dist 增量'], ['other', '其余引擎载荷']]) {
    const s = r.slices[key]
    L.push(`| ${label} | ${fmtInt(s.files)} | ${fmtInt(s.rawBytes)} | ${fmtInt(s.compressedBytes)} | ${fmtInt(s.recordBytes)} |`)
  }
  L.push('')
  L.push('- `compressedBytes` = 纯压缩数据流；`recordBytes` = local header + 路径名 + 压缩数据（含 header 开销，所以切片 record 之和 = local records）。')
  L.push('- 前端 dist 增量指注入到锚点包 `dist/**` 的发布载荷；stub `package.json` 与引擎其余文件归入“其余引擎载荷”。')
  L.push('')
  L.push('## 按 npm 包聚合（按写入 archive 的 record 字节降序）')
  L.push('')
  const topN = 20
  L.push('| # | 包 | 文件 | 原始字节 | 压缩数据流字节 | record 字节 |')
  L.push('| ---: | --- | ---: | ---: | ---: | ---: |')
  r.packages.slice(0, topN).forEach((p, i) => {
    L.push(`| ${i + 1} | \`${p.name}\` | ${fmtInt(p.files)} | ${fmtInt(p.rawBytes)} | ${fmtInt(p.compressedBytes)} | ${fmtInt(p.recordBytes)} |`)
  })
  if (r.packages.length > topN) {
    const rest = r.packages.slice(topN)
    L.push(`| … | 其余 ${rest.length} 个包合计 | ${fmtInt(rest.reduce((n, p) => n + p.files, 0))} | ${fmtInt(rest.reduce((n, p) => n + p.rawBytes, 0))} | ${fmtInt(rest.reduce((n, p) => n + p.compressedBytes, 0))} | ${fmtInt(rest.reduce((n, p) => n + p.recordBytes, 0))} |`)
  }
  L.push('')
  L.push(`完整聚合见同目录 \`engine-size-report.json\`（共 ${r.packages.length} 个包）；归档摘要与校验见 \`engine-manifest.json\` 与 \`engine.sha256\`。`)
  L.push('')
  return L.join('\n')
}

// ---- 主流程 ----------------------------------------------------------------------------------

function removeOldOutputs(outAbs) {
  for (const name of ['engine.zip', 'engine-manifest.json', 'engine.sha256', 'engine-size-report.json', 'engine-size-report.md']) {
    rmSync(join(outAbs, name), { recursive: true, force: true })
  }
}

function writeOutputsTransaction(outAbs, files) {
  const tmpSuffix = `.tmp-${process.pid}`
  const staged = []
  try {
    for (const [name, data] of files) {
      const finalPath = join(outAbs, name)
      const tmpPath = join(outAbs, `.${name}${tmpSuffix}`)
      writeFileSync(tmpPath, data)
      staged.push({ tmpPath, finalPath })
    }
    for (const s of staged) renameSync(s.tmpPath, s.finalPath)
  } catch (e) {
    for (const s of staged) {
      rmSync(s.tmpPath, { force: true })
      rmSync(s.finalPath, { force: true })
    }
    throw e
  }
}

function main() {
  const o = parseCli(process.argv.slice(2))
  if (o.help) { console.log(HELP); return }
  if (o._.length) throw err(`无法识别的参数：${o._.join(' ')}`)
  const release = !!o.release
  const dryRun = !!o['dry-run-fixture']
  if (release === dryRun) throw err('必须且只能指定 --release 或 --dry-run-fixture 之一')
  const allowReferenceDist = !!o['allow-reference-dist']
  if (release && allowReferenceDist) throw err('--release 不能与 --allow-reference-dist 同用（发布件必须来自干净上游 commit）')

  const required = ['engine-tree', 'dist-bundle', 'ledger-report', 'expected-dsh-version']
  if (release) required.push('expect-dist-digest', 'expect-artifact-name', 'expect-upstream-commit')
  for (const k of required) if (!o[k]) throw err(`缺少必需参数 --${k}`)

  const expectedDshVersion = checkVersionLabel(o['expected-dsh-version'], '--expected-dsh-version')
  const expectedAbi = o['expected-abi'] ?? 'arm64-v8a'
  if (release) {
    if (!HEX64_PATTERN.test(o['expect-dist-digest'])) throw err('--expect-dist-digest 必须是 64 位小写 hex')
    if (!HEX40_PATTERN.test(o['expect-upstream-commit'])) throw err('--expect-upstream-commit 必须是 40 位小写 hex')
  }

  const engineRoot = resolve(o['engine-tree'])
  const distBundle = resolve(o['dist-bundle'])
  const prebuiltsDir = resolve(o.prebuilts ?? join(ENGINE_DIR, 'prebuilts', expectedAbi))
  const outAbs = resolve(o.out ?? process.env.OUT_DIR ?? join(REPO_ROOT, 'out', 'engine'))
  if (outAbs === resolve(outAbs, sep)) throw err(`拒绝把文件系统根目录当作输出目录：${outAbs}`)
  {
    const rel = relative(engineRoot, outAbs)
    if (rel === '' || (!rel.startsWith('..') && !rel.startsWith(sep) && !/^[A-Za-z]:/.test(rel))) {
      throw err(`--out 不能位于 --engine-tree 内：${outAbs}`)
    }
  }
  if (!existsSync(engineRoot)) throw err(`--engine-tree 不存在：${engineRoot}`)
  mkdirSync(outAbs, { recursive: true })
  removeOldOutputs(outAbs) // 旧产物先清掉：本次任何校验失败都不会留下可误认的 engine.zip
  const cleanupAll = () => removeOldOutputs(outAbs)

  try {
    // 1) 台账门禁报告：ok && candidate == 本次版本
    const ledger = verifyLedgerReport(resolve(o['ledger-report']), expectedDshVersion)

    // 2) libnode 预编译清单：逐文件复核真实字节；libnode.so 的实际 sha 必须等于清单值
    const pre = verifyPrebuilts(prebuiltsDir, expectedAbi, release)

    // 3) dist 独立复核：重算规范清单/digest，核对版本、文件集合、index 引用；
    //    同时与 build-dsh-web-dist 的 job outputs（digest / artifact-name / 锁定 commit）比对。
    const allowRef = dryRun && allowReferenceDist
    const dist = verifyDistBundle({
      distDir: join(distBundle, 'dist'),
      manifestPath: join(distBundle, 'dist-manifest.json'),
      expectedDshVersion,
      expectedDigest: o['expect-dist-digest'],
      expectedArtifactName: o['expect-artifact-name'],
      expectedUpstreamCommit: o['expect-upstream-commit'],
      allowReferenceCommit: allowRef,
      label: 'dist 下载复核',
    })
    if (release && !HEX40_PATTERN.test(dist.manifest.upstreamCommit)) throw err('release：dist upstreamCommit 不是干净的 40 位 commit')

    // 4) 引擎树版本三方核对：已安装 @deepseek-ai/dsh == dist.version == 台账目标
    const installedPkgPath = join(engineRoot, 'node_modules', '@deepseek-ai', 'dsh', 'package.json')
    const { value: installedPkg } = readJsonFile(installedPkgPath, '引擎树已安装的 @deepseek-ai/dsh/package.json')
    if (installedPkg.name !== '@deepseek-ai/dsh') throw err(`已安装 dsh 包名异常：${installedPkg.name}`)
    if (installedPkg.version !== expectedDshVersion) {
      throw err(`引擎树已安装 @deepseek-ai/dsh@${installedPkg.version} ≠ 台账目标 ${expectedDshVersion}`)
    }
    if (dist.manifest.dshVersion !== installedPkg.version) {
      throw err(`dist dshVersion=${dist.manifest.dshVersion} ≠ 引擎 dsh ${installedPkg.version}`)
    }
    const rootPkgPath = join(engineRoot, 'package.json')
    let rootPkg = null
    if (existsSync(rootPkgPath)) rootPkg = readJsonFile(rootPkgPath, '引擎树 package.json').value
    const declared = rootPkg?.dependencies?.['@deepseek-ai/dsh']
    if (declared !== undefined && declared !== expectedDshVersion) {
      throw err(`引擎树 package.json 声明 @deepseek-ai/dsh=${JSON.stringify(declared)} 不是锁定版本 ${expectedDshVersion}`)
    }
    const engineVersion = checkVersionLabel(
      o['engine-version'] ?? (typeof rootPkg?.version === 'string' ? rootPkg.version : expectedDshVersion),
      '--engine-version',
    )
    if (release && !o['engine-version']) throw err('release profile 要求显式 --engine-version（由发布线给定，暂存树 package.json 的 version 不足以定版）')

    // 5) D1 注入（最后一次安装之后、封包之前）与 §3.5 锚点自检
    const injection = injectFrontendAnchor(engineRoot, join(distBundle, 'dist'), dist.manifest)
    const anchor = verifyAnchorAndDist(engineRoot, expectedDshVersion, dist.manifest, injection.stubText)

    // 6) 枚举 node_modules 全树：只收普通文件，固定排序；符号链接/特殊文件一律失败
    const nmRoot = join(engineRoot, 'node_modules')
    const nmStat = lstatSyncSafe(nmRoot)
    if (!nmStat || nmStat.isSymbolicLink() || !nmStat.isDirectory()) throw err(`引擎树缺少普通目录 node_modules：${nmRoot}`)
    const nmRel = walkRegularFiles(nmRoot, '引擎 node_modules')
    const binDirs = []
    for (const rel of nmRel) if (rel.split('/').includes('.bin')) binDirs.push(rel)
    if (binDirs.length) {
      throw err(`引擎 node_modules 含 npm .bin shim 目录/文件（共 ${binDirs.length} 项，首项 ${binDirs[0]}）：装配阶段必须剪枝；引擎载荷不允许符号链接或可执行 shim`)
    }
    const entries = nmRel.map((rel) => {
      const zipPath = `node_modules/${rel}`
      if (!isSafeRelPath(zipPath)) throw err(`载荷路径非法（含反斜杠或越界段）：${zipPath}`)
      const data = readFileSync(join(nmRoot, ...rel.split('/')))
      return { path: zipPath, data, bytes: data.length, sha256: sha256Hex(data) }
    }).sort((a, b) => utf8Compare(a.path, b.path))
    if (entries.length === 0) throw err('引擎 node_modules 为空，拒绝出包')
    const payloadListing = entries.map((e) => `${e.sha256}  ${e.bytes}  ${e.path}\n`).join('')
    const payloadDigest = sha256Hex(Buffer.from(payloadListing, 'utf8'))
    const payloadBytes = entries.reduce((n, e) => n + e.data.length, 0)
    // 注入的 dist 必须原样出现在载荷清单里（防止注入后又被覆盖/漏收）
    for (const f of injectedDistFiles(dist.manifest.files)) {
      if (!entries.some((e) => e.path === f.path && e.sha256 === f.sha256 && e.bytes === f.bytes)) {
        throw err(`载荷清单缺少或改动了注入文件：${f.path}`)
      }
    }

    // 7) 确定性 zip + 立即自检（解析中央目录/逐条解压/CRC/内容哈希/固定元数据）
    const zip = packZip(entries)
    const zipCheck = verifyZipBuffer(zip.buffer, entries)
    if (zipCheck.rawTotal !== payloadBytes) throw err('zip 自检：解压总字节与载荷不一致')
    const zipSha256 = sha256Hex(zip.buffer)

    // 8) <sha16> 草案序列化：libnode 产物清单行 + 注入后 dist 文件清单行（均按路径 UTF-8 升序）
    const injectedListing = injectedDistFiles(dist.manifest.files)
      .sort((a, b) => utf8Compare(a.path, b.path))
      .map((f) => `${f.sha256}  ${f.bytes}  ${f.path}\n`).join('')
    const fingerprintInput = Buffer.concat([
      Buffer.from(pre.canonicalListing, 'utf8'), Buffer.from(injectedListing, 'utf8'),
    ])
    const engineSha256 = sha256Hex(fingerprintInput)
    const engineSha16 = engineSha256.slice(0, 16)

    // 9) engine-manifest.json（不含时间戳/绝对路径，可复现；zip 摘要在封包后登记）
    const manifest = {
      schemaVersion: 1,
      kind: 'engine-manifest',
      profile: release ? 'release' : 'dry-run-fixture',
      releaseEligible: release,
      ...(release ? {} : {
        notes: [
          '本机干跑试跑件（dry-run-fixture）：引擎树为合成夹具，dist 为 S-1a dirty 工作树参考载荷，libnode 为真实预编译产物的清单记录；',
          '不可发布、不可作为真机验收件；正式发布件只能由 release-engine.yml 的 --release 路径产出。',
        ],
      }),
      engineVersion,
      dshVersion: expectedDshVersion,
      nodeVersion: pre.nodeVersion,
      nodeCommit: pre.nodeCommit,
      abi: pre.abi,
      // nodeAbiTag：native 产物标签（plan.html §4 引擎清单字段，:326）：abi + Node 版本，
      // 由 prebuilts SHA256SUMS.json 派生；壳侧用它判断「引擎要求的 native 是否需 APK 更新」。
      // native/ 产物标签的精确格式由 t9/t2 定稿后统一，发布侧与壳侧必须同格式。
      nodeAbiTag: `${pre.abi}-${pre.nodeVersion}`,
      // format：engine.zip 归档格式标识（plan.html :359 前置判定字段之一）。
      format: 'engine-zip-1',
      // keyId：发布签名密钥 id（T501）。release 模式必须由环境注入，缺失即失败；
      // 干跑无签名概念，固定 null。
      keyId: release ? (process.env.ENGINE_SIGN_KEY_ID?.trim() || null) : null,
      engineSha256,
      engineSha16,
      ledger: { candidate: ledger.candidate, base: ledger.base, ok: ledger.ok },
      dist: {
        version: dist.manifest.dshVersion,
        sha256: dist.digest,
        sha8: dist.sha8,
        artifact: dist.artifactName,
        upstreamCommit: dist.manifest.upstreamCommit,
        manifestSha256: dist.manifestSha256,
        fileCount: dist.fileCount,
        bytes: dist.totalBytes,
        files: dist.files,
      },
      libnode: {
        abi: pre.abi,
        nodeVersion: pre.nodeVersion,
        nodeCommit: pre.nodeCommit,
        sha256: pre.libnode.sha256,
        bytes: pre.libnode.bytes,
        tocSha256: pre.toc.sha256,
        tocBytes: pre.toc.bytes,
        prebuiltDigest: pre.prebuiltDigest,
        listedFiles: pre.listedFiles,
        listedBytes: pre.listedBytes,
      },
      payload: {
        algorithm: 'sha256',
        canonicalLine: '<sha256>  <bytes>  <zipPath>\\n',
        files: entries.length,
        bytes: payloadBytes,
        digest: payloadDigest,
      },
      archive: {
        name: 'engine.zip',
        bytes: zip.buffer.length,
        sha256: zipSha256,
        entries: entries.length,
        compression: 'deflate-9 (zlib level 9, memLevel 8, windowBits 15); store when deflate is not smaller',
        zip64: zip.zip64,
        order: 'zipPath UTF-8 bytewise ascending',
        mtime: '1980-01-01T00:00:00Z (DOS date 0x0021, time 0x0000)',
        fileMode: '0100644 (external attrs 0x81A40000)',
        generalPurposeFlags: '0x0800 (UTF-8)',
        extraFields: zip.zip64 ? 'ZIP64 (0x0001)：条目数 > 65535 时 EOCD 计数走 ZIP64 EOCD record；单值溢出 32 位时走 extra' : 'none',
      },
      reports: {
        checksums: 'engine.sha256',
        sizeJson: 'engine-size-report.json',
        sizeMarkdown: 'engine-size-report.md',
      },
    }
    if (release && !manifest.keyId) {
      throw new Error('release 模式缺少 ENGINE_SIGN_KEY_ID：发布件 engine-manifest.keyId 必须由发布环境注入（T501 签名密钥 id），缺失即失败，不产出 engine.zip')
    }
    const sizeReport = buildSizeReport(manifest, zip, zip.perEntry)
    const sizeMarkdown = renderSizeMarkdown(sizeReport, manifest)
    const manifestText = `${JSON.stringify(manifest, null, 2)}\n`
    const checksumText = `${zipSha256}  engine.zip\n`

    // 10) 所有内容在内存中算完后一次落盘；失败不留任何本次输出。
    writeOutputsTransaction(outAbs, [
      ['engine.zip', zip.buffer],
      ['engine-manifest.json', manifestText],
      ['engine.sha256', checksumText],
      ['engine-size-report.json', `${JSON.stringify(sizeReport, null, 2)}\n`],
      ['engine-size-report.md', sizeMarkdown],
    ])

    const artifactName = release
      ? `engine-bundle-${engineSha16}`
      : `engine-dryrun-fixture-${engineSha16}`
    appendGithubOutputs(o['github-output'] ?? process.env.GITHUB_OUTPUT, {
      'artifact-name': artifactName,
      'engine-version': engineVersion,
      'engine-sha256': zipSha256,
      'engine-sha16': engineSha16,
      'dist-digest': dist.digest,
      'release-eligible': String(release),
    })

    console.log('')
    console.log(`[engine-pack] 模式: ${manifest.profile}（releaseEligible=${release}）${release ? '' : ' — 试跑件，不可发布'}`)
    console.log(`[engine-pack] 台账门禁: ok=${ledger.ok} candidate=${ledger.candidate} base=${ledger.base}`)
    console.log(`[engine-pack] dsh/engine/Node/ABI: ${expectedDshVersion} / ${engineVersion} / ${pre.nodeVersion} / ${pre.abi}`)
    console.log(`[engine-pack] dist: ${dist.fileCount} 文件 / ${dist.totalBytes} B / sha256=${dist.digest} / sha8=${dist.sha8}`)
    console.log(`[engine-pack] dist artifact=${dist.artifactName} upstreamCommit=${dist.manifest.upstreamCommit}`)
    console.log(`[engine-pack] libnode: sha256=${pre.libnode.sha256} bytes=${pre.libnode.bytes}（${pre.listedFiles} 项预编译清单逐文件复核通过）`)
    console.log(`[engine-pack] 锚点: ${injection.injected ? '本次写入' : '幂等复用'} ${ANCHOR_REL}；require.resolve 自检通过`)
    console.log(`[engine-pack]   resolved=${anchor.resolved}`)
    console.log(`[engine-pack]   dist/index.html 存在；stub.version=${expectedDshVersion} == dist.version == 台账目标；exports 含 ./package.json 与 ./dist/*`)
    console.log(`[engine-pack] payload: ${entries.length} 文件 / ${payloadBytes} B / 清单摘要=${payloadDigest}`)
    console.log(`[engine-pack] engineSha16=${engineSha16}（sha256=${engineSha256}）`)
    console.log(`[engine-pack] engine.zip: ${zip.buffer.length} B / sha256=${zipSha256}`)
    console.log(`[engine-pack] 体积: 原始 ${payloadBytes} B → 归档 ${zip.buffer.length} B（节省 ${sizeReport.compression.savedPercent}%，归档/原始=${sizeReport.compression.ratio}）`)
    console.log(`[engine-pack] 前端 dist 切片: ${sizeReport.slices.frontendDist.files} 文件 / 原始 ${sizeReport.slices.frontendDist.rawBytes} B / 写入 archive ${sizeReport.slices.frontendDist.recordBytes} B`)
    console.log(`[engine-pack] 输出目录: ${outAbs}`)
    console.log(`[engine-pack]   engine.zip / engine-manifest.json / engine.sha256 / engine-size-report.{json,md}`)
    console.log(`[engine-pack] artifact-name=${artifactName}`)
    console.log(`[engine-pack] ${release ? 'PASS（release）' : 'PASS（dry-run-fixture；非发布件）'}`)
  } catch (e) {
    cleanupAll()
    throw e
  }
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    main()
  } catch (e) {
    console.error(`[engine-pack] 错误: ${e.message}`)
    if (process.env.DEBUG) console.error(e.stack)
    console.error('[engine-pack] 未产出 engine.zip')
    process.exit(1)
  }
}

export { packZip, verifyZipBuffer, crc32 }
