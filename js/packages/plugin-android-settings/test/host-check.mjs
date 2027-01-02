/**
 * t17 FR-SET-4（M4）主机侧回归：@dsh-android/plugin-android-settings 双半契约。
 *
 * 覆盖：
 *  ① 主机半（index.js）：apply(ctx) 注册 webserver/index-inject 监听器，向每个
 *     渲染页注入 { kind:'global', name:'__DSH_DSHA_DEVICE__', value:{engine,plugin} }
 *     行（与 directory-picker-auto 广告行同构）；engine 版本解析失败时诚实占位。
 *  ② 浏览器半（client/client.js）：__ModuleLoader__.load 捕获工厂；工厂求值后
 *     exports.name/inject/apply 齐备；apply(ctx) 注册 locale 字典（NS=android-settings）
 *     与 settings.section 区块（id=android-settings，label thunk，inject 供 t）。
 *
 * 运行：node test/host-check.mjs（仓库根任意 cwd；纯 Node，无网络）。
 */
import { readFileSync } from 'node:fs'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { dirname, join } from 'node:path'

const here = dirname(fileURLToPath(import.meta.url))
const pkgDir = join(here, '..')
let passed = 0
let failed = 0

function check(name, condition) {
  if (condition) {
    passed++
    console.log(`PASS: ${name}`)
  } else {
    failed++
    console.log(`FAIL: ${name}`)
  }
}

function eq(actual, expected, name) {
  check(`${name} (got=${JSON.stringify(actual)} want=${JSON.stringify(expected)})`, actual === expected)
}

// ---- ① 主机半 ----
const host = await import(pathToFileURL(join(pkgDir, 'index.js')).href)

eq(host.name, 'android-settings', 'host half name')
check('host half exports apply function', typeof host.apply === 'function')

const listeners = []
const ctx = {
  on(event, fn) {
    eq(event, 'webserver/index-inject', 'host apply registers index-inject listener')
    listeners.push(fn)
  },
}
host.apply(ctx)
check('host apply registered one listener', listeners.length === 1)

const table = []
listeners[0](table)
eq(table.length, 1, 'listener pushes one row per rendered page')
eq(table[0].kind, 'global', 'row kind is global')
eq(table[0].name, '__DSH_DSHA_DEVICE__', 'row name is the device facts key')
const facts = table[0].value
check('facts value is an object', facts !== null && typeof facts === 'object')
eq(facts.plugin, 'android-settings', 'facts.plugin names the plugin')
check(
  'facts.engine is a non-empty honest string (real version or unknown, never guessed)',
  typeof facts.engine === 'string' && facts.engine.length > 0,
)

// ---- ② 浏览器半 ----
const clientSrc = readFileSync(join(pkgDir, 'client', 'client.js'), 'utf8')
let loaded = null
const window = {
  __ModuleLoader__: {
    load(opts) {
      loaded = opts
    },
  },
}
// client.js 是宿主惰性加载器契约的普通脚本（非 ESM）：在受控全局下求值。
new Function('window', clientSrc).call(window, window)
check('client half calls __ModuleLoader__.load', loaded !== null)
eq(loaded.id, '@dsh-android/plugin-android-settings', 'loader id is the package name')
check(
  'client bundle hardcodes the shell deep link (dshdroid://settings)',
  clientSrc.includes("var DEEP_LINK = 'dshdroid://settings'"),
)

const reactStub = {
  createElement(type, props, ...children) {
    // real React flattens nested arrays; mirror that so the component can
    // build a children array and hand it over as one argument.
    const flat = []
    for (const child of children) {
      if (Array.isArray(child)) flat.push(...child)
      else flat.push(child)
    }
    return { type, props, children: flat }
  },
}
const exports = loaded.factory((spec) => {
  eq(spec, 'react', 'factory requires react from the loader module table')
  return reactStub
})
eq(exports.name, 'android-settings', 'client half name')
check(
  'client half inject faces',
  Array.isArray(exports.inject) &&
    exports.inject.length === 2 &&
    exports.inject[0] === 'slots' &&
    exports.inject[1] === 'locale',
)
check('client half exports apply', typeof exports.apply === 'function')

const localeCalls = []
const sectionInjects = []
const registered = []
const ctx2 = {
  effect(disposer, label) {
    eq(label, 'android-settings: dictionaries', 'locale registration is an effect')
    disposer()
  },
  locale: {
    register(ns, dicts) {
      localeCalls.push([ns, dicts])
      return () => {}
    },
    bind(ns) {
      eq(ns, 'android-settings', 'locale bind uses the plugin namespace')
      return (key) => `t(${key})`
    },
  },
  slots: {
    inject(slot, fn) {
      sectionInjects.push(slot)
      return fn()
    },
    register(options, component) {
      registered.push({ options, component })
      return () => {}
    },
  },
}
exports.apply(ctx2)

eq(localeCalls.length, 1, 'apply registers dictionaries once')
eq(localeCalls[0][0], 'android-settings', 'dictionary namespace')
const dicts = localeCalls[0][1]
eq(Object.keys(dicts).length, 4, 'dictionaries cover zh/en/ja/ru')
for (const lang of ['zh', 'en', 'ja', 'ru']) {
  eq(typeof dicts[lang].nav, 'string', `dictionary ${lang} has nav copy`)
  eq(dicts[lang].deepLink, 'dshdroid://settings', `dictionary ${lang} deep link literal matches shell scheme`)
}

eq(sectionInjects.length, 1, 'apply injects settings.section once')
eq(sectionInjects[0], 'settings.section', 'injected slot is settings.section')
eq(registered.length, 1, 'one section entry registered')
const options = registered[0].options
eq(options.name, 'settings.section', 'registration name')
eq(options.id, 'android-settings', 'section id')
eq(options.order, 90, 'section order')
check('label is a locale thunk', typeof options.label === 'function')
eq(options.label(), 't(nav)', 'label thunk reads bound locale')
eq(options.locale, 'android-settings', 'registration locale namespace')
check('inject face supplies t', typeof options.inject === 'function')
const injectedProps = options.inject()
eq(injectedProps.t('openNative'), 't(openNative)', 'section receives bound t')

// 区块组件：渲染出只读状态行 + 原生设置跳转按钮（深链字面量口径一致）
const element = registered[0].component({ t: (key) => `t(${key})` })
eq(element.type, 'div', 'section renders a container')
const button = element.children.find((child) => child.type === 'button')
check('section renders a jump button', button !== undefined)
const buttonText = JSON.stringify(button.children).includes('t(openNative)')
check('button copy comes from locale', buttonText)
const hint = element.children.find((child) => child.type === 'div' && JSON.stringify(child.children).includes('t(deepLink)'))
check('hint shows the deep link copy key (dshdroid://settings in real dictionaries)', hint !== undefined)

console.log(`host-check: passed=${passed} failed=${failed}`)
if (failed > 0) process.exit(1)
