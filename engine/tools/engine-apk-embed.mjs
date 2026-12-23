#!/usr/bin/env node
// T14 · D-3 内嵌形态主机侧干跑：把 engine-pack 的确定性产物整理成 APK 可消费的暂存树。
// T27 增补：--stripped-root 让 release 内嵌交付 strip 版 libnode.so（体积线要求）。
// 只做“多 ABI 校验 + 确定性暂存 + 清单”，不建 Gradle、不签名、不声称 APK 已实测。
//
// 推荐装载：assets/engine/ = 首启解包的只读出厂基线；lib/<abi>/ = PackageManager 安装的原生库。
// 本文件的 apk-embed-manifest.json 是给壳工程/T102 的构建期输入，不是运行时清单的替代品。
import { spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import {
  appendFileSync, closeSync, copyFileSync, existsSync, fstatSync, lstatSync, mkdirSync, openSync, readFileSync, readSync, readdirSync,
  renameSync, rmSync, writeFileSync,
} from 'node:fs'
import { dirname, isAbsolute, join, relative, resolve, sep } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const ENGINE_DIR = resolve(HERE, '..')
const REPO_ROOT = resolve(ENGINE_DIR, '..')
const PACK = join(HERE, 'engine-pack.mjs')
const KNOWN_ABIS = ['arm64-v8a', 'x86_64']
// 按当前已测 libnode.so 的 DT_NEEDED：libc++_shared.so 不在系统公开库之列，须随 APK 的 lib/<abi>/ 交付。
// libm/libdl/libc 由系统提供；liblog 的链接期修复由 t9/t15 原生线完成，本脚本不夹带 liblog shim。
const REQUIRED_RUNTIME_LIBS = { 'arm64-v8a': ['libc++_shared.so'], x86_64: ['libc++_shared.so'] }

// U-3 定案（t43 实测，2026-12-23，证据 spike/evidence/T103-split/）：
//   候选 A 单 ABI / B 双 ABI / C per-ABI split（AAB per-abi split）。
//   C 每包实测：arm64 split 190,428,131 B（sha256 c4f9a22b…）、x86_64 split 191,902,679 B（ae1b54db…），
//   均过硬线 220 MB（86.4% / 87.2%），压软线 182 MB 约 5%。比 t17 草案预测（146.8–148.8 MB）大 ~43 MB，
//   差因 = t10 engine.zip 闭包缺 13,311 文件（23 个 @deepseek-ai 包等），closure-extra.zip 补齐后
//   完整性优先于软线。B（双 ABI 一体）≈ 两包之和 382 MB 爆硬线，出局。
//   split 构建器：spike/tools/t103-split/build.ps1（stored libnode + zipalign -p 4 + v3 签名）。

const BOOLEAN_KEYS = new Set(['release', 'dry-run-fixture', 'allow-reference-dist', 'help'])
const VALUE_KEYS = new Set([
  'engine-tree', 'dist-bundle', 'ledger-report', 'expected-dsh-version', 'engine-version', 'out',
  'expect-dist-digest', 'expect-artifact-name', 'expect-upstream-commit', 'github-output',
  'abis', 'prebuilts-root', 'runtime-libs', 'stripped-root', 'from-staging',
])

const HELP = `用法（T14 内嵌形态草案；入口 engine/build-engine.sh --layout apk-embed）

  bash engine/build-engine.sh --release | --dry-run-fixture --layout apk-embed [engine-pack 原有参数...]
    [--abis arm64-v8a[,x86_64]]       # 规范顺序输出；默认 arm64-v8a；x86_64 需 engine/prebuilts/x86_64 就绪
    [--prebuilts-root <目录>]          # 默认 engine/prebuilts；每个 ABI 取 <root>/<abi>/SHA256SUMS.json
    [--runtime-libs <目录>]            # 含 <abi>/libc++_shared.so；未给时回退到预编译目录内同名普通文件
  [--stripped-root <目录>]           # 含 <abi>/libnode.so.stripped（t9/t27 strip 产物）；给了则 lib/<abi>/libnode.so 用 strip 版，未给保持未 strip（干跑口径）
  [--split --from-staging <目录>]    # per-abi split 模式（U-3=C）：按 ABI 各出一套暂存树 <out>/split/<abi>/（每包只含该 ABI 的 lib/<abi>，
                                     # assets/engine 载荷与 ABI 无关，两包共用同一份）；--from-staging 复用既有双 ABI 暂存树
                                     # （engine-pack 输入不可全量复跑时的口径），不带则走完整 engine-pack 链；输出 apk-embed-split-manifest.json

  沿用 engine-pack 的全部输入/发布语义参数（--engine-tree、--dist-bundle、--ledger-report、
  --expected-dsh-version、--engine-version、--expect-dist-digest、--expect-artifact-name、
  --expect-upstream-commit、--out、--github-output、--allow-reference-dist）。
  apk-embed 模式不接受 --expected-abi / --prebuilts：由 --abis / --prebuilts-root 取代。

输出（<out>/，确定性、无时间戳/绝对路径）：
  assets/engine/{engine.zip,engine-manifest.json,engine.sha256,engine-size-report.json,.md}
  lib/<abi>/{libnode.so,libc++_shared.so}
  apk-embed-manifest.json、apk-embed.sha256
  （APK 内 lib/ 未压缩时 gzip/deflate 不会缩小安装包；压缩需壳工程显式 legacy packaging，见证据 README。）
任何 ABI 校验失败/缺运行时依赖/多 ABI 的 engine.zip 不一致，均不留下本次输出。`

function err(msg) { return new Error(`[engine-apk-embed] ${msg}`) }
function hex(buf) { return createHash('sha256').update(buf).digest('hex') }
function shaFile(file) { return hex(readFileSync(file)) }
// Android 15+ 的 16 KB 页设备要求所有随 APK 交付的 ELF 其 PT_LOAD p_align 为 2 的幂且 ≥16384
// （arm64 产物也可能只有 4096；NDK r30 默认 flexible page sizes 给出 16384，但不能靠默认值，逐枚自检）。
function elfLoadInfo(file, expectedAbi) {
  const machineName = { 183: 'AArch64', 62: 'x86-64' }
  const expectedMachine = { 'arm64-v8a': 183, x86_64: 62 }[expectedAbi]
  let fd
  try {
    fd = openSync(file, 'r')
    if (fstatSync(fd).size < 64) throw new Error('文件不足 64 字节')
    const eh = Buffer.alloc(64)
    if (readSync(fd, eh, 0, 64, 0) !== 64) throw new Error('ELF 头读取不完整')
    if (eh.subarray(0, 4).toString('hex') !== '7f454c46' || eh[4] !== 2 || eh[5] !== 1) throw new Error('不是 ELF64 little-endian')
    const machine = eh.readUInt16LE(18)
    const phoff = Number(eh.readBigUInt64LE(32))
    const phentsize = eh.readUInt16LE(54)
    const phnum = eh.readUInt16LE(56)
    if (phentsize !== 56 || phnum < 1 || phnum > 1024 || !Number.isSafeInteger(phoff)) throw new Error(`程序头表异常（phentsize=${phentsize}, phnum=${phnum}）`)
    const ph = Buffer.alloc(phentsize * phnum)
    if (readSync(fd, ph, 0, ph.length, phoff) !== ph.length) throw new Error('程序头表读取不完整')
    const alignments = []
    for (let i = 0; i < phnum; i++) {
      const o = i * phentsize
      if (ph.readUInt32LE(o) !== 1) continue // PT_LOAD
      const align = Number(ph.readBigUInt64LE(o + 48))
      if (!Number.isSafeInteger(align) || align < 16384 || (align & (align - 1)) !== 0) {
        throw err(`ELF 页对齐自检失败：${file} PT_LOAD#${alignments.length} p_align=${align}，低于 16384 或非 2 的幂（16 KB 设备不兼容；请用 NDK r28+ flexible page sizes / -Wl,-z,max-page-size=16384 重建）`)
      }
      alignments.push(align)
    }
    if (!alignments.length) throw new Error('没有 PT_LOAD 段')
    if (machine !== expectedMachine) throw err(`ELF 架构不符：${file} e_machine=${machine}（${machineName[machine] ?? '未知'}），期望 ABI ${expectedAbi}（e_machine=${expectedMachine}）`)
    return { format: 'ELF64 little-endian', machine: machineName[machine], machineId: machine, programHeaders: phnum, ptLoadCount: alignments.length, loadAlignments: alignments, minLoadAlign: Math.min(...alignments), compatible16k: true, source: 'PT_LOAD.p_align' }
  } catch (e) {
    if (e.message?.startsWith('[engine-apk-embed]')) throw e
    throw err(`无法通过 ELF 装载自检：${file}：${e.message}`)
  } finally {
    if (fd !== undefined) closeSync(fd)
  }
}
function utf8Compare(a, b) { return Buffer.compare(Buffer.from(a, 'utf8'), Buffer.from(b, 'utf8')) }
function posix(p) { return p.split(sep).join('/') }
function isInside(parent, child) {
  const rel = relative(parent, child)
  return rel === '' || (rel !== '..' && !rel.startsWith(`..${sep}`) && !isAbsolute(rel))
}
function removeOwnedOutputs(outAbs, abis) {
  for (const rel of ['apk-embed-manifest.json', 'apk-embed.sha256']) rmSync(join(outAbs, rel), { force: true })
  rmSync(join(outAbs, 'assets', 'engine'), { recursive: true, force: true })
  for (const abi of KNOWN_ABIS) rmSync(join(outAbs, 'lib', abi), { recursive: true, force: true })
  for (const dir of [join(outAbs, 'assets'), join(outAbs, 'lib')]) {
    try { if (existsSync(dir) && readdirSync(dir).length === 0) rmSync(dir, { recursive: true, force: true }) } catch { /* 忽略清理竞态 */ }
  }
}

function parseCli(argv) {
  const out = {}
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    if (!a.startsWith('--')) throw err(`无法识别的参数：${a}`)
    const eq = a.indexOf('=')
    const key = eq >= 0 ? a.slice(2, eq) : a.slice(2)
    if (BOOLEAN_KEYS.has(key)) {
      if (eq >= 0) throw err(`开关 --${key} 不接受值`)
      out[key] = true
    } else if (VALUE_KEYS.has(key)) {
      if (eq >= 0) { out[key] = a.slice(eq + 1); if (!out[key]) throw err(`--${key} 不能为空`) }
      else { if (i + 1 >= argv.length) throw err(`选项 --${key} 缺少值`); out[key] = argv[++i] }
    } else {
      throw err(`内嵌模式不支持的参数 --${key}（--expected-abi/--prebuilts 请改用 --abis/--prebuilts-root）`)
    }
  }
  return out

}

function normalizeAbis(raw) {
  const asked = String(raw ?? 'arm64-v8a').split(',').map((s) => s.trim())
  if (asked.some((s) => !s)) throw err('--abis 含空项')
  if (new Set(asked).size !== asked.length) throw err('--abis 含重复 ABI')
  for (const abi of asked) if (!KNOWN_ABIS.includes(abi)) throw err(`不支持的 ABI：${abi}（当前仅 ${KNOWN_ABIS.join(' / ')}）`)
  return KNOWN_ABIS.filter((abi) => asked.includes(abi))
}

function locateRuntimeLibs(abi, prebuiltDir, runtimeRoot) {
  const out = []
  for (const name of REQUIRED_RUNTIME_LIBS[abi]) {
    const file = runtimeRoot ? join(resolve(runtimeRoot), abi, name) : join(prebuiltDir, name)
    const st = existsSync(file) ? lstatSync(file) : null
    if (!st || st.isSymbolicLink() || !st.isFile() || st.size === 0) {
      throw err(`ABI ${abi} 缺少必需运行时库 ${name}（查找位置：${runtimeRoot ? `--runtime-libs ${resolve(runtimeRoot)}/${abi}/` : '预编译目录'}）。libnode.so 的 DT_NEEDED 含 libc++_shared.so；请用 --runtime-libs 指向固定版本 NDK 的 sysroot aarch64-linux-android 对应文件，或由 t9 预编译清单提供`)
    }
  out.push({ name, file, src: file, bytes: st.size, sha256: shaFile(file), elf: elfLoadInfo(file, abi) })
  }
  return out
}

function githubAppend(file, pairs) {
  if (!file) return
  appendFileSync(file, Object.entries(pairs).map(([k, v]) => `${k}=${v}\n`).join(''), 'utf8')
}

function main() {
  const o = parseCli(process.argv.slice(2))
  if (o.help) { console.log(HELP); return }
  const release = !!o.release
  const dryRun = !!o['dry-run-fixture']
  if (release === dryRun) throw err('必须且只能指定 --release 或 --dry-run-fixture 之一')
  if (release && o['allow-reference-dist']) throw err('--release 不能与 --allow-reference-dist 同用')
  const required = ['engine-tree', 'dist-bundle', 'ledger-report', 'expected-dsh-version']
  if (release) required.push('expect-dist-digest', 'expect-artifact-name', 'expect-upstream-commit', 'engine-version')
  for (const k of required) if (!o[k]) throw err(`缺少必需参数 --${k}`)

  const abis = normalizeAbis(o.abis)
  const splitMode = !!o.split
  const fromStaging = o['from-staging'] ? resolve(o['from-staging']) : null
  if (splitMode) {
    if (fromStaging) {
      if (!existsSync(join(fromStaging, 'assets', 'engine'))) throw err(`--from-staging 缺少 assets/engine：${fromStaging}`)
      for (const abi of abis) if (!existsSync(join(fromStaging, 'lib', abi))) throw err(`--from-staging 缺少 lib/${abi}：${join(fromStaging, 'lib', abi)}`)
    }
    if (fromStaging && isInside(engineRoot, fromStaging)) throw err('--from-staging 不能位于 --engine-tree 内')
  }
  const engineRoot = resolve(o['engine-tree'])
  const prebuiltsRoot = resolve(o['prebuilts-root'] ?? join(ENGINE_DIR, 'prebuilts'))
  if (!existsSync(engineRoot)) throw err(`--engine-tree 不存在：${engineRoot}`)
  const outAbs = resolve(o.out ?? process.env.OUT_DIR ?? join(REPO_ROOT, 'out', 'engine'))
  if (outAbs === resolve(outAbs, sep)) throw err(`拒绝把文件系统根目录当作输出目录：${outAbs}`)
  if (isInside(engineRoot, outAbs)) throw err(`--out 不能位于 --engine-tree 内：${outAbs}`)
  if (isInside(outAbs, engineRoot)) throw err(`--engine-tree 不能位于 --out 内：${engineRoot}`)
  if (isInside(engineRoot, prebuiltsRoot)) throw err('--prebuilts-root 不能位于 --engine-tree 内')
  if (o['runtime-libs'] && isInside(engineRoot, resolve(o['runtime-libs']))) throw err('--runtime-libs 不能位于 --engine-tree 内')
  const strippedRoot = o['stripped-root'] ? resolve(o['stripped-root']) : null
  if (strippedRoot && isInside(engineRoot, strippedRoot)) throw err('--stripped-root 不能位于 --engine-tree 内')

  mkdirSync(outAbs, { recursive: true })
  removeOwnedOutputs(outAbs, abis)
  const workRoot = join(dirname(outAbs), `.engine-apk-embed-work-${process.pid}-${Date.now().toString(36)}`)
  const staging = join(outAbs, `.apk-embed-staging-${process.pid}-${Date.now().toString(36)}`)
  const cleanup = () => {
    rmSync(workRoot, { recursive: true, force: true })
    rmSync(staging, { recursive: true, force: true })
    removeOwnedOutputs(outAbs, abis)
  }

  try {
    // 每个 ABI 都独立走完整 engine-pack（台账、预编译清单、dist、D1 注入、zip 自检），不绕过 t3 门禁。
    const runs = []
    for (const abi of abis) {
      const prebuiltDir = join(prebuiltsRoot, abi)
      if (!existsSync(prebuiltDir)) throw err(`预编译目录不存在：${prebuiltDir}（ABI ${abi} 尚未产出；该 ABI 未就绪时不得宣称支持它）`)
      const runtimeLibs = locateRuntimeLibs(abi, prebuiltDir, o['runtime-libs'])
      // t27：release 内嵌必须用 strip 版 libnode.so（未 strip 138 MB 级击穿体积线）；
      // strip 保留程序头，16 KB 对齐断言对 strip 版同样成立。--stripped-root 未给时保持旧口径（未 strip，干跑兼容）。
      let libnodeSrc = join(prebuiltDir, 'libnode.so')
      let libnodeVariant = 'unstripped'
      if (strippedRoot) {
        const sf = join(strippedRoot, abi, 'libnode.so.stripped')
        const st = existsSync(sf) ? lstatSync(sf) : null
        if (!st || st.isSymbolicLink() || !st.isFile() || st.size === 0) {
          throw err(`--stripped-root 指定但 ABI ${abi} 缺少 ${sf}；release 内嵌必须交付 strip 版 libnode.so（llvm-objcopy --strip-all 产物）`)
        }
        libnodeSrc = sf
        libnodeVariant = 'stripped'
      }
      const libnodeElf = elfLoadInfo(libnodeSrc, abi)
      // 16 KB 页对齐断言（两枚 ABI 都验）：实测 PT_LOAD.p_align 必须 ≥16384 且为 2 的幂；
      // 若 SHA256SUMS.json 记录了 elf_alignment 段（x86_64 已落盘），再与实测交叉核对。
      const recorded = readRecordedAlignment(abi, prebuiltDir)
      if (recorded.recorded && libnodeElf.minLoadAlign !== recorded.recorded.min) {
        throw err(`16 KB 对齐记录与实测不符（${abi}）：SHA256SUMS.json min_pt_load_p_align_bytes=${recorded.recorded.min}，实测 minLoadAlign=${libnodeElf.minLoadAlign}`)
      }
      if (recorded.recorded && Array.isArray(recorded.recorded.all) && recorded.recorded.all.length) {
        if (recorded.recorded.all.length !== libnodeElf.loadAlignments.length
          || recorded.recorded.all.some((v, i) => v !== libnodeElf.loadAlignments[i])) {
          throw err(`16 KB 对齐逐段不符（${abi}）：SHA256SUMS.json pt_load_p_align_bytes=[${recorded.recorded.all.join(',')}]，实测=[${libnodeElf.loadAlignments.join(',')}]`)
        }
      }
      const workOut = join(workRoot, abi)
      if (splitMode && fromStaging) {
        // split + --from-staging：复用既有双 ABI 暂存树（engine-pack 全量输入在本机不可复跑时的口径）。
        // 仍逐枚跑 ELF/16KB 自检与运行时库定位；engine.zip 直接取来源树，哈希与清单交叉核对。
        const dualAssets = join(fromStaging, 'assets', 'engine')
        const zipFile = join(dualAssets, 'engine.zip')
        const zst = existsSync(zipFile) ? lstatSync(zipFile) : null
        if (!zst || zst.isSymbolicLink() || !zst.isFile() || zst.size === 0) throw err(`--from-staging 缺少 assets/engine/engine.zip（ABI ${abi}）`)
        const zipBytes = zst.size
        const zipSha = shaFile(zipFile)
        const manifestFile = join(fromStaging, 'apk-embed-manifest.json')
        let prevManifest = null
        if (existsSync(manifestFile)) {
          try { prevManifest = JSON.parse(readFileSync(manifestFile, 'utf8')) } catch { prevManifest = null }
        }
        if (prevManifest && prevManifest.archive && prevManifest.archive.sha256 && prevManifest.archive.sha256 !== zipSha) {
          throw err(`--from-staging 的 apk-embed-manifest.json 与 engine.zip 哈希不符（ABI ${abi}）`)
        }
        runs.push({ abi, prebuiltDir, runtimeLibs, libnodeSrc, libnodeVariant: 'unstripped', libnodeElf, recorded, workOut: fromStaging, manifest: prevManifest, zipFile, zipBytes, zipSha, packStdout: '' })
      } else {
        const childArgs = []
        for (const k of ['release', 'dry-run-fixture', 'allow-reference-dist']) if (o[k]) childArgs.push(`--${k}`)
        for (const k of ['engine-tree', 'dist-bundle', 'ledger-report', 'expected-dsh-version', 'engine-version', 'expect-dist-digest', 'expect-artifact-name', 'expect-upstream-commit']) {
          if (o[k] !== undefined) childArgs.push(`--${k}`, o[k])
        }
        childArgs.push('--prebuilts', prebuiltDir, '--expected-abi', abi, '--out', workOut)
        const env = { ...process.env }
        delete env.GITHUB_OUTPUT // 由本包装器统一写一次 outputs，避免每个 ABI 重复追加
        const r = spawnSync(process.execPath, [PACK, ...childArgs], { encoding: 'utf8', env, maxBuffer: 8 * 1024 * 1024 })
        if (r.error) throw err(`无法启动 engine-pack：${r.error.message}`)
        if (r.status !== 0) {
          const detail = `${r.stdout ?? ''}${r.stderr ?? ''}`.trim().split(/\r?\n/).slice(-8).join('\n')
          throw err(`engine-pack 在 ABI ${abi} 失败（exit ${r.status}）：\n${detail}`)
        }
        const manifestFile = join(workOut, 'engine-manifest.json')
        const manifest = JSON.parse(readFileSync(manifestFile, 'utf8'))
        if (manifest.kind !== 'engine-manifest' || manifest.abi !== abi || manifest.releaseEligible !== release) throw err(`engine-pack 产物元数据异常（ABI ${abi}）`)
        if (manifest.archive.name !== 'engine.zip' || !/^[0-9a-f]{64}$/.test(manifest.archive.sha256)) throw err(`engine-pack archive 清单异常（ABI ${abi}）`)
        const zipFile = join(workOut, 'engine.zip')
        const zipBytes = lstatSync(zipFile).size
        const zipSha = shaFile(zipFile)
        if (zipSha !== manifest.archive.sha256 || zipBytes !== manifest.archive.bytes) throw err(`engine.zip 字节/哈希与清单不符（ABI ${abi}）`)
        if (manifest.libnode.abi !== abi) throw err(`engine-manifest libnode.abi 不符（ABI ${abi}）`)
        runs.push({ abi, prebuiltDir, runtimeLibs, libnodeSrc, libnodeVariant, libnodeElf, recorded, workOut, manifest, zipFile, zipBytes, zipSha, packStdout: r.stdout ?? '' })
      }
    }
    const primary = runs[0]
    if (!splitMode) {
      for (const r of runs.slice(1)) {
        if (r.zipSha !== primary.zipSha) throw err(`多 ABI 的 engine.zip 不一致：${primary.abi}=${primary.zipSha} vs ${r.abi}=${r.zipSha}（纯 JS 引擎载荷应与 ABI 无关，拒绝产出混合件）`)
        if (r.manifest.dshVersion !== primary.manifest.dshVersion || r.manifest.engineVersion !== primary.manifest.engineVersion || r.manifest.dist.sha256 !== primary.manifest.dist.sha256) throw err(`多 ABI 的 engine-manifest 核心版本/dist 不一致：${r.abi}`)
      }
    }

    // 在 out 内暂存，全部算完后才搬到正式位置；任何失败由 cleanup 清掉本次暂存与半成品。
    // split 模式（U-3=C）：每个 ABI 各一套暂存树，写入 <out>/split/<abi>/；载荷与 ABI 无关，两包共用同一 engine.zip。
    const assetFiles = []
    const collectAssetFiles = (srcRoot) => {
      const files = []
      for (const name of ['engine.zip', 'engine-manifest.json', 'engine.sha256', 'engine-size-report.json', 'engine-size-report.md']) {
        const src = join(srcRoot, name)
        if (!existsSync(src)) continue
        files.push({ path: `assets/engine/${name}`, src, bytes: lstatSync(src).size, sha256: shaFile(src) })
      }
      return files
    }
    if (splitMode) {
      for (const r of runs) {
        // engine-pack 产物的载荷在 workOut 顶层；--from-staging 的载荷在 assets/engine 下。
        const assetRoot = fromStaging ? join(fromStaging, 'assets', 'engine') : r.workOut
        const abiAssetFiles = collectAssetFiles(assetRoot)
        if (!abiAssetFiles.length) throw err(`split 模式缺 assets/engine 载荷（ABI ${r.abi}）`)
        if (abiAssetFiles.find((f) => f.path.endsWith('/engine.zip')).sha256 !== r.zipSha) throw err(`split 树 engine.zip 哈希漂移（ABI ${r.abi}）`)
        assetFiles.push(...abiAssetFiles)
      }
    } else {
      const assetDir = join(staging, 'assets', 'engine')
      mkdirSync(assetDir, { recursive: true })
      for (const name of ['engine.zip', 'engine-manifest.json', 'engine.sha256', 'engine-size-report.json', 'engine-size-report.md']) {
        const src = join(primary.workOut, name)
        const dst = join(assetDir, name)
        copyFileSync(src, dst)
        const bytes = lstatSync(dst).size
        assetFiles.push({ path: `assets/engine/${name}`, bytes, sha256: shaFile(dst) })
      }
      if (assetFiles.find((f) => f.path.endsWith('/engine.zip')).sha256 !== primary.zipSha) throw err('暂存后 engine.zip 哈希漂移')
    }
    assetFiles.sort((a, b) => utf8Compare(a.path, b.path))

    const abiRows = []
    for (const r of runs) {
      const libs = []
      const libFiles = [{ name: 'libnode.so', src: r.libnodeSrc, bytes: lstatSync(r.libnodeSrc).size, sha256: shaFile(r.libnodeSrc), elf: r.libnodeElf, variant: r.libnodeVariant }, ...r.runtimeLibs]
      for (const f of libFiles) {
        const dst = join(staging, 'lib', r.abi, f.name)
        mkdirSync(dirname(dst), { recursive: true })
        copyFileSync(f.src, dst)
        const st = lstatSync(dst)
        const sha = shaFile(dst)
        if (st.size !== f.bytes || sha !== f.sha256) throw err(`暂存后 lib/${r.abi}/${f.name} 与源清单不符`)
        libs.push({ name: f.name, path: `lib/${r.abi}/${f.name}`, bytes: st.size, sha256: sha, role: f.name === 'libnode.so' ? 'node-runtime' : 'cxx-runtime', elf: f.elf, ...(f.name === 'libnode.so' ? { variant: f.variant } : {}) })
      }
      libs.sort((a, b) => utf8Compare(a.path, b.path))
      abiRows.push({
        abi: r.abi,
        libs,
        libnodeVariant: r.libnodeVariant,
        recordedAlignment: r.recorded.recorded ? {
          min: r.recorded.recorded.min, all: r.recorded.recorded.all,
          pageSize16kbAligned: r.recorded.recorded.pageSize16kbAligned, conclusion: r.recorded.recorded.conclusion,
        } : null,
        recordedAlignmentNote: r.recorded.note,
        engineSha256: r.manifest.engineSha256,
        engineSha16: r.manifest.engineSha16,
        libnode: { sha256: r.manifest.libnode.sha256, bytes: r.manifest.libnode.bytes, tocSha256: r.manifest.libnode.tocSha256, prebuiltDigest: r.manifest.libnode.prebuiltDigest, listedFiles: r.manifest.libnode.listedFiles, listedBytes: r.manifest.libnode.listedBytes },
      })
    }
    abiRows.sort((a, b) => utf8Compare(a.abi, b.abi))
    const archiveSha16 = primary.zipSha.slice(0, 16)
    const artifactName = release ? `apk-embed-${archiveSha16}` : `apk-embed-dryrun-fixture-${archiveSha16}`
    if (splitMode) {
      // split 清单：每包独立条目（libs 只含本 ABI），archive 载荷两包共用同一份。
      const splitManifest = {
        schemaVersion: 1,
        kind: 'apk-embed-split',
        profile: release ? 'release' : 'dry-run-fixture',
        releaseEligible: release,
        decision: 'U-3=C（AAB per-abi split，stored 档）：每包 lib/ 只含本 ABI，assets/engine 载荷与 ABI 无关',
        engineVersion: primary.manifest?.engineVersion ?? null,
        dshVersion: primary.manifest?.dshVersion ?? null,
        abis: abiRows.map((row) => ({
          abi: row.abi,
          tree: `split/${row.abi}`,
          libs: row.libs,
          libnodeVariant: row.libnodeVariant,
          recordedAlignment: row.recordedAlignment,
        })),
        archive: {
          name: 'assets/engine/engine.zip',
          bytes: primary.zipBytes,
          sha256: primary.zipSha,
          sha16: archiveSha16,
          abiIndependent: true,
        },
        assets: {
          root: 'assets/engine',
          unpackAtRuntime: true,
          reason: 'assets 为 APK 内只读流，Node 的 fs/require 与 native addon 不能直接在 ZIP 上执行；壳首次启动流式解包并校验整树后启用。',
          files: assetFiles,
        },
        pageSize16k: {
          policy: '每枚随 APK 交付的 .so 的每个 PT_LOAD p_align 必须 ≥16384 且为 2 的幂；不满足则本脚本 fail closed',
          checked: abiRows.flatMap((r) => r.libs.map((l) => ({ path: l.path, machine: l.elf.machine, loadAlignments: l.elf.loadAlignments, minLoadAlign: l.elf.minLoadAlign, compatible16k: l.elf.compatible16k }))),
        },
        install: {
          nativeLibs: abiRows.flatMap((r) => r.libs.map((l) => l.path)),
          assetDir: 'assets/engine',
          runtimeDir: 'files/engine/<engine.zip sha256 前 16 位>/',
          extraction: 'first-launch-copy-or-extract-then-verify-then-atomic-rename',
        },
      }
      const splitRoot = join(outAbs, 'split')
      rmSync(splitRoot, { recursive: true, force: true })
      for (const row of abiRows) {
        const abiRoot = join(splitRoot, row.abi)
        mkdirSync(join(abiRoot, 'assets', 'engine'), { recursive: true })
        for (const f of assetFiles) copyFileSync(f.src, join(abiRoot, 'assets', 'engine', basename(f.path)))
        for (const l of row.libs) {
          const dst = join(abiRoot, 'lib', row.abi, l.name)
          mkdirSync(dirname(dst), { recursive: true })
          copyFileSync(l.src, dst)
          const st = lstatSync(dst)
          if (st.size !== l.bytes || shaFile(dst) !== l.sha256) throw err(`split 树 lib/${row.abi}/${l.name} 与源清单不符`)
        }
      }
      const splitManifestText = `${JSON.stringify(splitManifest, null, 2)}\n`
      const splitManifestSha = hex(Buffer.from(splitManifestText, 'utf8'))
      writeFileSync(join(splitRoot, 'apk-embed-split-manifest.json'), splitManifestText, 'utf8')
      writeFileSync(join(splitRoot, 'apk-embed-split.sha256'), `${splitManifestSha}  apk-embed-split-manifest.json\n`, 'utf8')
      rmSync(staging, { recursive: true, force: true }); rmSync(workRoot, { recursive: true, force: true })
      console.log('')
      console.log(`[engine-apk-embed] layout=apk-embed-split profile=${splitManifest.profile}（per-abi 各出一包，U-3=C）`)
      for (const row of abiRows) for (const l of row.libs) console.log(`[engine-apk-embed] split/${row.abi}/${l.path}: ${l.bytes} B sha256=${l.sha256} ELF64 ${l.elf.machine} PT_LOAD p_align=[${l.elf.loadAlignments.join(',')}] min>=16384 PASS`)
      console.log(`[engine-apk-embed] split/assets/engine/engine.zip: ${primary.zipBytes} B sha256=${primary.zipSha}（两包共用同一份载荷）`)
      console.log(`[engine-apk-embed] apk-embed-split-manifest.json: ${Buffer.byteLength(splitManifestText)} B sha256=${splitManifestSha}`)
      console.log(`[engine-apk-embed] 输出目录: ${splitRoot}（per-abi 暂存树；未构建 APK/未签名）`)
      console.log('[engine-apk-embed] PASS')
      return
    }
    const manifest = {
      schemaVersion: 1,
      kind: 'apk-embed-bundle',
      profile: release ? 'release' : 'dry-run-fixture',
      releaseEligible: release,
      ...(release ? {} : { notes: [
        '本机干跑试跑件：引擎树为合成夹具，libnode 为仓库预编译产物（未重新构建），libc++_shared.so 为 NDK 运行时副本；',
        'apk-embed-manifest 仅描述主机侧暂存树，不是已打包/签名/安装的 APK；不可发布、不可作为真机验收件。',
      ] }),
      engineVersion: primary.manifest.engineVersion,
      dshVersion: primary.manifest.dshVersion,
      nodeVersion: primary.manifest.nodeVersion,
      nodeCommit: primary.manifest.nodeCommit,
      artifactName,
      abis: abiRows,
      archive: {
        name: 'assets/engine/engine.zip',
        bytes: primary.zipBytes,
        sha256: primary.zipSha,
        sha16: archiveSha16,
        entries: primary.manifest.archive.entries,
        abiIndependent: true,
        compression: primary.manifest.archive.compression,
        order: primary.manifest.archive.order,
        mtime: primary.manifest.archive.mtime,
        fileMode: primary.manifest.archive.fileMode,
        extraFields: primary.manifest.archive.extraFields,
      },
      assets: {
        root: 'assets/engine',
        unpackAtRuntime: true,
        reason: 'assets 为 APK 内只读流，Node 的 fs/require 与 native addon 不能直接在 ZIP 上执行；壳首次启动流式解包并校验整树后启用。',
        files: assetFiles,
      },
      pageSize16k: {
        policy: '每枚随 APK 交付的 .so 的每个 PT_LOAD p_align 必须 ≥16384 且为 2 的幂；不满足则本脚本 fail closed',
        checked: abiRows.flatMap((r) => r.libs.map((l) => ({ path: l.path, machine: l.elf.machine, loadAlignments: l.elf.loadAlignments, minLoadAlign: l.elf.minLoadAlign, compatible16k: l.elf.compatible16k }))),
        recordedAlignment: abiRows.map((r) => ({
          abi: r.abi, libnodeMin: r.libs.find((l) => l.name === 'libnode.so').elf.minLoadAlign,
          recordedMin: r.recordedAlignment?.min ?? null, all: r.recordedAlignment?.all ?? null,
          note: r.recordedAlignmentNote ?? '',
        })),
        note: '仅验证 ELF 头部/程序头对齐，不等价于真机成功 mmap 或 dlopen',
      },
      // APK 侧建议放置位置；本脚本只暂存树，不写 AndroidManifest/Gradle。
      install: {
        nativeLibs: abiRows.flatMap((r) => r.libs.map((l) => l.path)),
        assetDir: 'assets/engine',
        runtimeDir: 'files/engine/<engine.zip sha256 前 16 位>/',
        extraction: 'first-launch-copy-or-extract-then-verify-then-atomic-rename',
      },
      strip: {
        policy: 'release 内嵌 lib/<abi>/libnode.so 必须为 llvm-objcopy --strip-all 产物（--stripped-root）；未 strip 原件仅用于崩溃栈解析与预编译清单核对',
        perAbi: Object.fromEntries(abiRows.map((r) => [r.abi, r.libnodeVariant])),
      },
    }
    const manifestText = `${JSON.stringify(manifest, null, 2)}\n`
    const manifestSha256 = hex(Buffer.from(manifestText, 'utf8'))
    writeFileSync(join(staging, 'apk-embed-manifest.json'), manifestText, 'utf8')
    writeFileSync(join(staging, 'apk-embed.sha256'), `${manifestSha256}  apk-embed-manifest.json\n`, 'utf8')

    // 先清掉旧的本次自有输出，再把暂存树一次搬入 out。out 是专用暂存目录；若还留有非本工具文件则拒绝覆盖。
    removeOwnedOutputs(outAbs, abis)
    for (const dir of ['assets', 'lib']) if (existsSync(join(outAbs, dir))) throw err(`输出目录 ${join(outAbs, dir)} 含非本工具产物，请换用空目录/专用 --out；拒绝覆盖未知文件`)
    for (const name of ['apk-embed-manifest.json', 'apk-embed.sha256']) if (existsSync(join(outAbs, name))) throw err(`输出目录已有未预期的 ${name}，拒绝覆盖`)
    renameSync(join(staging, 'assets'), join(outAbs, 'assets'))
    renameSync(join(staging, 'lib'), join(outAbs, 'lib'))
    renameSync(join(staging, 'apk-embed-manifest.json'), join(outAbs, 'apk-embed-manifest.json'))
    renameSync(join(staging, 'apk-embed.sha256'), join(outAbs, 'apk-embed.sha256'))
    rmSync(staging, { recursive: true, force: true }); rmSync(workRoot, { recursive: true, force: true })

    githubAppend(o['github-output'], {
      'artifact-name': artifactName, 'layout': 'apk-embed', 'abis': abis.join(','),
      'engine-version': manifest.engineVersion, 'engine-zip-sha256': primary.zipSha,
      'apk-embed-manifest-sha256': manifestSha256, 'release-eligible': String(release),
    })
    for (const r of runs) {
      for (const line of r.packStdout.split(/\r?\n/)) if (line.startsWith('[engine-pack]')) console.log(line)
    }
    console.log('')
    console.log(`[engine-apk-embed] layout=apk-embed profile=${manifest.profile} releaseEligible=${release}`)
    console.log(`[engine-apk-embed] ABI=${abis.join(', ')}（每个 ABI 已独立通过 engine-pack 全部门禁）`)
    for (const row of abiRows) for (const l of row.libs) console.log(`[engine-apk-embed] ${l.path}: ${l.bytes} B sha256=${l.sha256} ELF64 ${l.elf.machine} PT_LOAD p_align=[${l.elf.loadAlignments.join(',')}] min>=16384 PASS`)
    for (const row of abiRows) {
      const libnode = row.libs.find((l) => l.name === 'libnode.so')
      let rec
      if (row.recordedAlignment) {
        rec = `SHA256SUMS.json 记录 min=${row.recordedAlignment.min} all=[${(row.recordedAlignment.all ?? []).join(',')}] 与实测一致`
      } else {
        rec = `SHA256SUMS.json 无 elf_alignment 记录段，仅实测（${row.recordedAlignmentNote ?? ''}）`
      }
      console.log(`[engine-apk-embed] 16KB 对齐断言（${row.abi} libnode.so）：实测 PT_LOAD p_align=[${libnode.elf.loadAlignments.join(',')}] min=${libnode.elf.minLoadAlign}；记录核对：${rec}`)
    }
    console.log(`[engine-apk-embed] assets/engine/engine.zip: ${primary.zipBytes} B sha256=${primary.zipSha}（${abis.length} ABI 字节一致）`)
    console.log(`[engine-apk-embed] assets/engine/ 共 ${assetFiles.length} 文件；engine-manifest.json 以主 ABI ${primary.abi} 记录单 ABI 字段，多 ABI 见 apk-embed-manifest.json`)
    console.log(`[engine-apk-embed] apk-embed-manifest.json: ${Buffer.byteLength(manifestText)} B sha256=${manifestSha256}`)
    console.log(`[engine-apk-embed] artifact-name=${artifactName}`)
    console.log(`[engine-apk-embed] 输出目录: ${outAbs}（仅暂存树；未构建 APK/未签名；${release ? 'release 语义' : '不可发布的干跑试跑件'}）`)
    console.log('[engine-apk-embed] PASS')
  } catch (e) {
    cleanup()
    throw e
  }
}

try { main() } catch (e) {
  console.error(e.message || String(e))
  if (process.env.DEBUG) console.error(e.stack)
  console.error('[engine-apk-embed] 未产出 apk-embed 暂存树')
  process.exit(1)
}
function readRecordedAlignment(abi, prebuiltDir) {
  // native1 落盘的 x86_64 SHA256SUMS.json 自带 elf_alignment 记录段；arm64 清单暂无该段。
  // 有记录就与实测 PT_LOAD.p_align 交叉核对；无记录只实测并在清单里注明（fail-closed 只在实测不达标时触发）。
  const sumsPath = join(prebuiltDir, 'SHA256SUMS.json')
  if (!existsSync(sumsPath)) return { recorded: null, note: `SHA256SUMS.json 不存在：${sumsPath}` }
  let sums
  try {
    sums = JSON.parse(readFileSync(sumsPath, 'utf8'))
  } catch (e) {
    return { recorded: null, note: `SHA256SUMS.json 解析失败：${e.message}` }
  }
  const rec = sums.elf_alignment
  if (!rec || typeof rec !== 'object') {
    return { recorded: null, note: 'SHA256SUMS.json 未记录 elf_alignment 段（仅实测核对）' }
  }
  const recordedMin = rec.min_pt_load_p_align_bytes
  const recordedAll = Array.isArray(rec.pt_load_p_align_bytes) ? rec.pt_load_p_align_bytes : null
  if (recordedMin !== undefined && (!Number.isSafeInteger(recordedMin) || recordedMin < 16384 || (recordedMin & (recordedMin - 1)) !== 0)) {
    throw err(`SHA256SUMS.json 记录的 min_pt_load_p_align_bytes 非法：${recordedMin}`)
  }
  return { recorded: { min: recordedMin, all: recordedAll, pageSize16kbAligned: rec.page_size_16kb_aligned, conclusion: rec.conclusion ?? null }, note: null }
}
