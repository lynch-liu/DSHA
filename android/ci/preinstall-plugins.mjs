#!/usr/bin/env node
// Build-time preinstall for the profile bundled into shell APKs.
// Network, package-manager state and output stay under the workspace build tree.
import { spawn } from 'node:child_process'
import {
  cpSync, existsSync, lstatSync, mkdirSync, readdirSync, readFileSync, realpathSync,
  rmSync, writeFileSync,
} from 'node:fs'
import { dirname, join, relative, resolve, sep } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const PLUGINS = [
  'dshmarket',
  'dsh-skin-market',
  '@nanmicoder/dsh-agent-teams',
  'dsh-claude-style',
  '@device1999/dsh-session-archive-delete',
  'dsh-better-sidebar',
  'billion-context',
  'dsh-help-me-to-ask',
  'dsh-subagent-models',
]
const PROFILE_REL = join('files', 'dsh-home', 'profiles', 'dsh-mobile')
const INSTALL_TIMEOUT_MS = 5 * 60 * 1000
const FETCH_TIMEOUT_MS = 30 * 1000

function fail(message) {
  throw new Error(message)
}

function parseArgs(argv) {
  const out = {}
  for (let i = 0; i < argv.length; i += 2) {
    const key = argv[i]
    if (!key?.startsWith('--') || argv[i + 1] === undefined) fail(`invalid argument near ${key ?? '<end>'}`)
    out[key.slice(2)] = argv[i + 1]
  }
  return out
}

function within(parent, child) {
  const rel = relative(resolve(parent), resolve(child))
  return rel !== '' && !rel.startsWith('..') && !rel.startsWith(sep)
}

async function fetchLatest(registry, name) {
  const url = `${registry.replace(/\/$/, '')}/${encodeURIComponent(name)}/latest`
  const response = await fetch(url, {
    headers: { accept: 'application/json' },
    signal: AbortSignal.timeout(FETCH_TIMEOUT_MS),
    cache: 'no-store',
  })
  if (!response.ok) fail(`${name}: registry returned HTTP ${response.status}`)
  const manifest = await response.json()
  if (manifest.name !== name) fail(`${name}: registry returned manifest for ${manifest.name}`)
  if (typeof manifest.version !== 'string'
    || !/^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$/.test(manifest.version)) {
    fail(`${name}: registry returned invalid latest version ${manifest.version}`)
  }
  return manifest
}

function assertCompatible(appBoot, manifest) {
  if (!manifest.dsh?.bundle) fail(`${manifest.name}@${manifest.version}: missing dsh.bundle declaration`)
  let issue
  try {
    issue = appBoot.evaluatePluginCompatibility(manifest)
  } catch (error) {
    fail(`${manifest.name}@${manifest.version}: compatibility check failed: ${error.message}`)
  }
  if (issue) {
    fail(`${appBoot.pluginCompatibilityWarning(issue)} Refusing to bundle an incompatible latest version.`)
  }
}

function runPnpm({ pnpm, profile, work, storeDir, cacheDir, registry, specs }) {
  const home = join(work, 'home')
  const emptyConfig = join(home, 'empty.npmrc')
  for (const dir of [home, join(home, 'cache'), join(home, 'config'), join(home, 'data'),
    join(home, 'state'), join(home, 'pnpm-home'), join(home, 'tmp'), cacheDir, storeDir]) {
    mkdirSync(dir, { recursive: true })
  }
  writeFileSync(emptyConfig, `registry=${registry}\n`, 'utf8')
  const env = {}
  for (const [key, value] of Object.entries(process.env)) {
    if (/^(npm_config_|pnpm_config_|xdg_)/i.test(key)) continue
    env[key] = value
  }
  Object.assign(env, {
    CI: 'true', NO_COLOR: '1', FORCE_COLOR: '0',
    TEMP: join(home, 'tmp'), TMP: join(home, 'tmp'), TMPDIR: join(home, 'tmp'),
    XDG_CACHE_HOME: join(home, 'cache'), XDG_CONFIG_HOME: join(home, 'config'),
    XDG_DATA_HOME: join(home, 'data'), XDG_STATE_HOME: join(home, 'state'),
    PNPM_HOME: join(home, 'pnpm-home'),
    npm_config_userconfig: emptyConfig, pnpm_config_userconfig: emptyConfig,
    npm_config_globalconfig: emptyConfig, pnpm_config_globalconfig: emptyConfig,
    npm_config_cache: cacheDir, pnpm_config_cache_dir: cacheDir,
    npm_config_store_dir: storeDir, pnpm_config_store_dir: storeDir,
    npm_config_manage_package_manager_versions: 'false',
    pnpm_config_manage_package_manager_versions: 'false',
    pnpm_config_update_notifier: 'false',
    pnpm_config_minimum_release_age: '0',
  })
  // pnpm.cjs runs under the already-selected Node, avoiding a user-owned .bin shim.
  const args = [
    pnpm, 'add', '--save-exact', '--ignore-scripts', '--reporter=append-only',
    '--store-dir', storeDir, '--cache-dir', cacheDir, '--registry', registry,
    '--config.node-linker=hoisted', '--config.auto-install-peers=false',
    ...specs,
  ]
  return new Promise((resolveRun, rejectRun) => {
    const child = spawn(process.execPath, args, {
      cwd: profile, env, windowsHide: true, stdio: ['ignore', 'pipe', 'pipe'],
    })
    let output = ''
    const collect = (chunk) => { output = (output + chunk.toString('utf8')).slice(-4 * 1024 * 1024) }
    child.stdout.on('data', collect)
    child.stderr.on('data', collect)
    const timer = setTimeout(() => {
      child.kill()
      rejectRun(new Error(`pnpm add timed out after ${INSTALL_TIMEOUT_MS} ms\n${output}`))
    }, INSTALL_TIMEOUT_MS)
    child.on('error', (error) => { clearTimeout(timer); rejectRun(error) })
    child.on('close', (code) => {
      clearTimeout(timer)
      resolveRun({ code, output })
    })
  })
}

function walkTree(root) {
  let files = 0
  let bytes = 0
  const links = []
  const visit = (dir) => {
    for (const entry of readdirSync(dir, { withFileTypes: true })) {
      const full = join(dir, entry.name)
      const rel = relative(root, full).replaceAll('\\', '/')
      const stat = lstatSync(full)
      if (stat.isSymbolicLink()) { links.push(rel); continue }
      if (stat.isDirectory()) visit(full)
      else if (stat.isFile()) { files++; bytes += stat.size }
    }
  }
  visit(root)
  return { files, bytes, links }
}

async function main() {
  const options = parseArgs(process.argv.slice(2))
  for (const key of ['profile', 'app-boot', 'pnpm', 'work', 'report', 'builtin-source']) {
    if (!options[key]) fail(`missing --${key}`)
  }
  const profile = resolve(options.profile)
  const payloadRoot = resolve(profile, '..', '..', '..', '..')
  if (!within(payloadRoot, profile) || relative(payloadRoot, profile) !== PROFILE_REL) {
    fail(`profile must be <payload>/${PROFILE_REL}, got ${profile}`)
  }
  const work = resolve(options.work)
  const reportPath = resolve(options.report)
  const buildRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..', 'build')
  if (!within(buildRoot, work) || !within(buildRoot, reportPath)) {
    fail('pnpm work, logs and reports must stay inside the repository android/build directory')
  }
  const registry = (options.registry ?? 'https://registry.npmjs.org').replace(/\/$/, '')
  const storeDir = join(work, 'store')
  const cacheDir = join(work, 'cache')
  const logPath = join(dirname(reportPath), 'preinstall-plugins.log')
  mkdirSync(dirname(reportPath), { recursive: true })
  mkdirSync(work, { recursive: true })
  const pkgPath = join(profile, 'package.json')
  if (!existsSync(pkgPath)) fail(`missing staged profile manifest: ${pkgPath}`)
  if (existsSync(join(profile, 'node_modules'))) fail(`staged profile node_modules must start clean: ${profile}`)

  const appBoot = await import(pathToFileURL(resolve(options['app-boot'])).href)
  const runtimeVersion = appBoot.getDshRuntimeVersion()
  const latest = await Promise.all(PLUGINS.map(name => fetchLatest(registry, name)))
  for (const manifest of latest) assertCompatible(appBoot, manifest)
  const specs = latest.map(p => `${p.name}@${p.version}`)
  console.log(`preinstall: resolving ${specs.length} npm latest versions against dsh ${runtimeVersion}`)
  for (const p of latest) console.log(`  ${p.name}@${p.version}`)

  const run = await runPnpm({ pnpm: resolve(options.pnpm), profile, work, storeDir, cacheDir, registry, specs })
  writeFileSync(logPath, run.output, 'utf8')
  if (run.code !== 0) fail(`pnpm add exited ${run.code}; see ${logPath}\n${run.output.slice(-6000)}`)

  const manifest = JSON.parse(readFileSync(pkgPath, 'utf8'))
  const deps = manifest.dependencies ?? {}
  const bundles = manifest.dsh?.profile?.bundles
  if (!Array.isArray(bundles)) fail('staged profile manifest has no dsh.profile.bundles array')
  for (const p of latest) {
    if (deps[p.name] !== p.version) fail(`${p.name}: manifest dependency ${deps[p.name]} != latest ${p.version}`)
    const installedPath = join(profile, 'node_modules', ...p.name.split('/'), 'package.json')
    if (!existsSync(installedPath)) fail(`${p.name}: package was not installed`)
    const installed = JSON.parse(readFileSync(installedPath, 'utf8'))
    if (installed.name !== p.name || installed.version !== p.version) {
      fail(`${p.name}: installed ${installed.name}@${installed.version}, expected ${p.name}@${p.version}`)
    }
    assertCompatible(appBoot, installed)
    if (!bundles.includes(p.name)) bundles.push(p.name)
  }
  writeFileSync(pkgPath, `${JSON.stringify(manifest, null, 2)}\n`, 'utf8')

  // Profile patches import these by bare name. They travel beside the npm plugins
  // because the profile now owns a real dependency directory, not an engine symlink.
  const builtinSource = resolve(options['builtin-source'])
  const builtins = []
  if (!existsSync(builtinSource)) fail(`missing built-in package source: ${builtinSource}`)
  for (const entry of readdirSync(builtinSource, { withFileTypes: true })) {
    if (!entry.isDirectory()) continue
    const destination = join(profile, 'node_modules', '@dsh-android', entry.name)
    if (existsSync(destination)) fail(`built-in package collides with npm dependency: @dsh-android/${entry.name}`)
    cpSync(join(builtinSource, entry.name), destination, { recursive: true, errorOnExist: true })
    builtins.push(`@dsh-android/${entry.name}`)
  }
  if (!builtins.includes('@dsh-android/plugin-device') || !builtins.includes('@dsh-android/android-shell')) {
    fail('built-in source is incomplete (plugin-device and android-shell are required by the profile patch)')
  }

  const modules = join(profile, 'node_modules')
  const tree = walkTree(modules)
  if (tree.links.length > 0) fail(`installed tree contains symlinks: ${tree.links.slice(0, 8).join(', ')}`)
  const realModules = realpathSync(modules)
  if (realModules !== modules) fail(`node_modules escaped the staged profile: ${realModules}`)

  const report = {
    schemaVersion: 1,
    generatedAt: new Date().toISOString(),
    policy: 'npm latest resolved at every DSHA build; exact versions installed with lifecycle scripts disabled',
    registry,
    dshRuntimeVersion: runtimeVersion,
    plugins: latest.map(p => ({ name: p.name, version: p.version, requested: 'latest', bundle: true, compatible: true })),
    builtins,
    bundles: [...bundles],
    tree: { files: tree.files, bytes: tree.bytes, symlinks: tree.links.length },
  }
  writeFileSync(reportPath, `${JSON.stringify(report, null, 2)}\n`, 'utf8')
  console.log(`preinstall: ${latest.length} plugins + ${builtins.length} built-ins, ${tree.files} files, ${(tree.bytes / 1048576).toFixed(1)} MiB`)
  console.log(`preinstall: report ${reportPath}`)
}

main().catch((error) => {
  console.error(`preinstall: ${error.message}`)
  process.exitCode = 1
})
