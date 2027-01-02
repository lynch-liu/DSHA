#!/usr/bin/env node
// verify-source-gate.mjs — 源码级防回归门禁（零 Android SDK 依赖，GitHub Actions CI 直接跑）
// 目标：杜绝「M4/t4/t7/t82-t85 修复漏提交、被分叉树抹掉、兼容钩子退回死代码、插件 engines.dsh 漂移」再次合入 main。
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..')
const failures = []
const checks = []

function check(id, desc, ok, detail = '') {
  checks.push({ id, desc, ok, detail })
  if (!ok) failures.push(`[FAIL] ${id}: ${desc}${detail ? ` — ${detail}` : ''}`)
}

function readText(rel) {
  const full = path.join(root, rel)
  if (!fs.existsSync(full)) return null
  return fs.readFileSync(full, 'utf8')
}

function exists(rel) {
  return fs.existsSync(path.join(root, rel))
}

// 1) 关键壳侧源码文件必须在位（防 staged 漏提交导致 worktree 缺失）
const requiredKotlin = [
  'android/src/com/dsh/shell/MainActivity.kt',
  'android/src/com/dsh/shell/EngineService.kt',
  'android/src/com/dsh/shell/EngineInstaller.kt',
  'android/src/com/dsh/shell/EngineUpdater.kt',
  'android/src/com/dsh/shell/EngineDownloader.kt',
  'android/src/com/dsh/shell/EngineManagementScreen.kt',
  'android/src/com/dsh/shell/PluginAssetCompat.kt',
  'android/src/com/dsh/shell/LanLoopbackRelay.kt',
  'android/src/com/dsh/shell/LoopbackPort.kt',
  'android/src/com/dsh/shell/ProfilePatchMerge.kt',
  'android/src/com/dsh/shell/DeepLink.kt',
  'android/src/com/dsh/shell/SettingsActivity.kt',
  'android/src/com/dsh/shell/ConfigViewerActivity.kt',
  'android/src/com/dsh/shell/PermissionActivity.kt',
  'android/src/com/dsh/shell/FloatingBallService.kt',
  'android/src/com/dsh/shell/DshWidgetProvider.kt',
  'android/src/com/dsh/shell/Shortcuts.kt',
  'android/src/com/dsh/shell/AutomationActivity.kt',
  'android/src/com/dsh/shell/AppNotesStore.kt',
  'android/src/com/dsh/shell/UiKit.kt',
  'android/src/com/dsh/shell/DeviceShell.kt',
  'android/src/com/dsh/shell/ProotRuntime.kt',
  'android/src/com/dsh/shell/trigger/TriggerHub.kt',
]
for (const rel of requiredKotlin) {
  check(`SRC-${path.basename(rel)}`, `关键源码存在: ${rel}`, exists(rel))
}

// 2) 关键资源文件必须在位（防 fresh worktree 缺 res/ 导致 aapt2 红）
const requiredRes = [
  'android/res/values/themes.xml',
  'android/res/values/strings.xml',
  'android/res/mipmap-anydpi-v26/ic_launcher.xml',
  'android/res/xml/shortcuts.xml',
  'android/res/xml/dsh_widget_info.xml',
  'android/res/xml/network_security_config.xml',
  'android/res/xml/accessibility_service_config.xml',
]
for (const rel of requiredRes) {
  check(`RES-${path.basename(rel)}`, `关键资源存在: ${rel}`, exists(rel))
}

// 3) MainActivity.kt 核心接线（t7 / t83 / t11 / t13）
const mainKt = readText('android/src/com/dsh/shell/MainActivity.kt') ?? ''
const idxCompat = mainKt.indexOf('PluginAssetCompat.intercept(')
const idxMainFrameReturn = mainKt.indexOf('if (!request.isForMainFrame)')
check(
  'HOOK-FR-COMPAT-1',
  'MainActivity.shouldInterceptRequest 中 PluginAssetCompat.intercept 必须在 isForMainFrame 早退之前（t7）',
  idxCompat !== -1 && idxMainFrameReturn !== -1 && idxCompat < idxMainFrameReturn,
  `idxCompat=${idxCompat}, idxMainFrameReturn=${idxMainFrameReturn}`,
)
check(
  'HOOK-T83-BUNDLE',
  'MainActivity 调用 PluginAssetCompat.interceptBundle 重写账号流（t83）',
  mainKt.includes('PluginAssetCompat.interceptBundle('),
)
check(
  'HOOK-T83-CSP-IMG',
  'MainActivity CSP img-src 放行 https: 头像（t83）',
  /img-src[^;]*https:/.test(mainKt),
)
check(
  'HOOK-T11-DEEPLINK',
  'MainActivity 接入 DeepLink.parse 与 SettingsActivity（t11/t13）',
  mainKt.includes('DeepLink.parse(') && mainKt.includes('SettingsActivity::class.java'),
)
const deepLinkKt = readText('android/src/com/dsh/shell/DeepLink.kt') ?? ''
check(
  'DEEPLINK-DQA17-NATIVE-HOSTS',
  'DeepLink 支持 permissions/engine/diagnostics/automation 原生落点（D-QA-17）',
  deepLinkKt.includes('"permissions"') &&
    deepLinkKt.includes('"engine"') &&
    deepLinkKt.includes('"diagnostics"') &&
    deepLinkKt.includes('"automation"') &&
    mainKt.includes('DeepLink.Page.PERMISSIONS') &&
    mainKt.includes('PermissionActivity::class.java'),
)
check(
  'UX-BACK-AND-FILE-CHOOSER',
  'MainActivity 支持预测性返回拦截（OnBackInvokedDispatcher）与文件选择器（onShowFileChooser）',
  mainKt.includes('registerOnBackInvokedCallback') && mainKt.includes('override fun onShowFileChooser('),
)
const permKt = readText('android/src/com/dsh/shell/PermissionActivity.kt') ?? ''
check(
  'UX-PERM-SCROLLABLE',
  'PermissionActivity 具备 ScrollView、系统栏 inset 与冷启动 AppContext 兜底',
  permKt.includes('ScrollView') && permKt.includes('applySystemBarInsets') && permKt.includes('AppContext.set('),
)

// 4) PluginAssetCompat.kt 核心能力（t4 .br 兜底 + t83 账号流）
const compatKt = readText('android/src/com/dsh/shell/PluginAssetCompat.kt') ?? ''
check(
  'COMPAT-T4-BR',
  'PluginAssetCompat 支持 .br 压缩资产兜底（claude-style mascot 动画，t4）',
  compatKt.includes('.br') && compatKt.includes('Content-Encoding'),
)
check(
  'COMPAT-T83-UNWRAP',
  'PluginAssetCompat 包含 rewriteAccountFrameUnwrap（t83）',
  compatKt.includes('rewriteAccountFrameUnwrap'),
)

// 5) EngineService / EngineInstaller / DeviceShell / native 接线
const engineSvc = readText('android/src/com/dsh/shell/EngineService.kt') ?? ''
check('SVC-T82-RELAY', 'EngineService 接入 LanLoopbackRelay（t82 登录回环中继）', engineSvc.includes('LanLoopbackRelay'))
check('SVC-T10-TRIGGER', 'EngineService 初始化 TriggerHub（t10）', engineSvc.includes('TriggerHub.init'))
check(
  'PERSIST-STABLE-LOOPBACK-PORT',
  'EngineService 使用单机固定回环端口（BUG-PERSIST-2，防重启换端口丢 localStorage/IndexedDB）',
  engineSvc.includes('LoopbackPort.forEngine(filesDir)') &&
    engineSvc.includes('LoopbackPort.stablePort(filesDir)') &&
    !engineSvc.includes('if (lanEnabled) 8787 else 0'),
)

const installer = readText('android/src/com/dsh/shell/EngineInstaller.kt') ?? ''
check('INST-T85-REFRESH', 'EngineInstaller 包含 refreshBundledAndroidPlugins（t85）', installer.includes('refreshBundledAndroidPlugins'))
check(
  'PERSIST-PATCH-NON-DESTRUCTIVE',
  'EngineInstaller 禁止整份覆盖用户 cordis.patch.yml，改为 ProfilePatchMerge 无损合并（BUG-PERSIST-1）',
  installer.includes('ProfilePatchMerge.merge(') &&
    installer.includes('rel == PROFILE_PATCH_REL') &&
    !installer.includes('src.copyTo(dst, overwrite = true)'),
)
check(
  'UPGRADE-FACTORY-BASELINE',
  'EngineInstaller.decideEnsure 识别覆盖安装旧出厂基线升级（BUG-UPGRADE-1）',
  installer.includes('recordedBaselineSha16') &&
    installer.includes('current == recordedBaselineSha16') &&
    installer.includes('isOtaEngine(') &&
    installer.includes('OTA_MARKER'),
)
const prootKt = readText('android/src/com/dsh/shell/ProotRuntime.kt') ?? ''
check(
  'PROOT-SELF-HEAL-BINARY',
  'ProotRuntime.ensureProotBinaries 按字节差异原子自愈旧损坏二进制',
  prootKt.includes('needsBinaryUpdate('),
)

const devShell = readText('android/src/com/dsh/shell/DeviceShell.kt') ?? ''
check('SHELL-M41-LINKER64', 'DeviceShell 包含 execViaLinker64（M4.1）', devShell.includes('fun execViaLinker64('))
check('SHELL-M43-PROOT', 'DeviceShell 包含 prootLaunch（M4.3）', devShell.includes('fun prootLaunch('))
check(
  'SHELL-M43-PROOT-LDPATH',
  'DeviceShell.prootLaunch 前置 prootBinDir 到 LD_LIBRARY_PATH（解析 libtalloc.so）',
  devShell.includes('envMap["LD_LIBRARY_PATH"]'),
)

const dshshellC = readText('android/jni/dshshell.c') ?? ''
check('NATIVE-T43-FLOCK', 'dshshell.c 设置 DSH_NATIVE_DIR（t43 libdsh_flock.so）', dshshellC.includes('setenv("DSH_NATIVE_DIR"'))

const androidEnv = readText('android/preload/android-env.cjs') ?? ''
check('ENV-M43-PROOT', 'android-env.cjs 包含 PROOT_SPIKE_FORCE_INTERP 透明层（M4.3）', androidEnv.includes('PROOT_SPIKE_FORCE_INTERP'))
check(
  'ENV-LINK-EACCES-FALLBACK',
  'android-env.cjs 包含进程级 fs.link/linkSync/promises.link SELinux EACCES 兜底并同步 ESM 导出',
  androidEnv.includes('LINK_FALLBACK_CODES') &&
    androidEnv.includes('fallbackLinkAsync') &&
    androidEnv.includes('syncBuiltinESMExports'),
)
check(
  'ENV-M43-PROOT-FLAGS',
  'android-env.cjs proot 参数必须绑定 linker64、设置 PROOT_TMP_DIR 且禁止传递 termux proot 不认识的 --',
  androidEnv.includes("'/system/bin/linker64:/system/bin/linker64'") &&
    androidEnv.includes('PROOT_TMP_DIR') &&
    !/args:\s*\[[^\]]*'--'/.test(androidEnv),
)
check(
  'ENV-M43-PROOT-LDPATH',
  'android-env.cjs 前置 homeBin 到 LD_LIBRARY_PATH 供 proot_dynamic 解析 libtalloc.so',
  androidEnv.includes('prependLdLibraryPath') && androidEnv.includes('withProotEnv'),
)

// 6) 自带 @dsh-android 插件 engines.dsh 必须一致（t85）
const bundledPkgs = [
  'js/packages/android-shell/package.json',
  'js/packages/plugin-device/package.json',
  'js/packages/plugin-android-settings/package.json',
]
const versions = {}
for (const rel of bundledPkgs) {
  const raw = readText(rel)
  if (!raw) {
    check(`PKG-${rel}`, `自带插件存在: ${rel}`, false)
    continue
  }
  const j = JSON.parse(raw)
  versions[rel] = j?.engines?.dsh ?? null
  check(`PKG-${path.basename(path.dirname(rel))}`, `${j.name} 声明了 engines.dsh`, Boolean(versions[rel]), String(versions[rel]))
}
const uniqueVersions = [...new Set(Object.values(versions).filter(Boolean))]
check(
  'PKG-ENGINES-MATCH',
  '三个 @dsh-android 自带插件的 engines.dsh 必须完全一致（防 t85 会话权限不可用）',
  uniqueVersions.length === 1 && Object.keys(versions).length === bundledPkgs.length,
  JSON.stringify(versions),
)

// 7) profile 配置与自有补丁（t6 / t17 / t84）
const pnpmWs = readText('files/dsh-home/profiles/dsh-mobile/pnpm-workspace.yaml') ?? ''
check('CFG-T6-MINAGE', 'pnpm-workspace.yaml 声明 minimumReleaseAge: 0（t6）', /minimumReleaseAge:\s*0/.test(pnpmWs))

const cordisPatch = readText('files/dsh-home/profiles/dsh-mobile/cordis.patch.yml') ?? ''
check(
  'CFG-CORDIS-PLUGINS',
  'cordis.patch.yml 挂载 android-shell 与 plugin-android-settings',
  cordisPatch.includes('@dsh-android/android-shell') && cordisPatch.includes('@dsh-android/plugin-android-settings'),
)
check(
  'PERM-CATALOG-WRITE-AND-NO-TERMUX',
  'PermissionCatalog 已移除 Termux 占位且 write_settings 为可检查的 SETTINGS 项',
  (() => {
    const pc = readText('android/src/com/dsh/shell/PermissionCatalog.kt') ?? ''
    const wsBlock = pc.slice(pc.indexOf('id = "write_settings"'), pc.indexOf('id = "location"'))
    return !pc.includes('id = "termux"') &&
      wsBlock.includes('PermissionKind.SETTINGS') &&
      wsBlock.includes('checkable = true') &&
      !wsBlock.includes('runtimePermissions')
  })(),
)
const controlKt = readText('android/src/com/dsh/shell/ControlChannel.kt') ?? ''
check(
  'CTRL-OPEN-FILE-VIEWER',
  'ControlChannel 处理 android/host/open_file 并拉起内置 ConfigViewerActivity',
  controlKt.includes('"android/host/open_file"') && controlKt.includes('ConfigViewerActivity::class.java'),
)
check(
  'ENV-OPEN-NATIVE-PATH',
  'android-env.cjs 定义 globalThis.__dshaOpenNativePath',
  androidEnv.includes('globalThis.__dshaOpenNativePath') && androidEnv.includes('android/host/open_file'),
)
check('PATCH-T84', 'js/patches/26-android-session-link-publish.patch 在位（t84）', exists('js/patches/26-android-session-link-publish.patch'))
check('PATCH-OPEN-FILE', 'js/patches/27-android-native-path-opener.patch 在位', exists('js/patches/27-android-native-path-opener.patch'))

// 8) build.ps1 防回归守卫检查（禁 D-QA-31 式 WARN 绕行）
const buildPs1 = readText('android/build.ps1') ?? ''
check('BUILD-FLOCK', 'build.ps1 编译并打包 libdsh_flock.so（t43）', buildPs1.includes('compile-flock.ps1') && buildPs1.includes('libdsh_flock.so'))
check(
  'BUILD-NO-WARN-BYPASS',
  'build.ps1 严禁放宽 DSH_CLIENT_VERSION 检查为 WARN 放行（废除 D-QA-31）',
  !buildPs1.includes('WARN no {}.DSH_CLIENT_VERSION') && buildPs1.includes('version literal is absent too'),
)
check(
  'BUILD-PROOT-SHA',
  'build.ps1 强制校验 proot_dynamic 好件 sha256（897ab31c...）',
  buildPs1.includes('897ab31c6e0339c44a7126315745a067b15c31fd34a7bf6b96b076b2f82cd2e8'),
)
check(
  'BUILD-T84-T85-GUARDS',
  'build.ps1 包含打包前 t84/t85/t6/open-file 硬校验',
  buildPs1.includes('REGRESSION GUARD (t84)') && buildPs1.includes('REGRESSION GUARD (t85)') && buildPs1.includes('REGRESSION GUARD (t6)') && buildPs1.includes('REGRESSION GUARD (open-file)'),
)

console.log(`verify-source-gate: ${checks.length - failures.length}/${checks.length} PASS`)
if (failures.length > 0) {
  for (const f of failures) console.error(f)
  process.exit(1)
}
