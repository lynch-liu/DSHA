/**
 * t17 FR-SET-4（M4）：`@dsh-android/plugin-android-settings` — 「Android 设备」设置区块插件。
 *
 * 真实能力在浏览器半（client/client.js）：往 `settings.section` 贡献一个只读状态 +
 * 「打开原生设置」按钮的区块，按钮跳 `dshdroid://settings` 深链（壳的 SettingsActivity
 * 落点，t13 已建）。本文件（主机半）做两件事：
 *
 * 1. 声明插件身份，让 Loader 把它装配进组合——浏览器半由宿主 clientModules 扫描本包
 *    `dsh.client` 清单后经 `__ModuleLoader__.load` 惰性加载（见 client/client.js 头注）。
 * 2. 经 `webserver/index-inject` 向每个渲染页注入一个 `global` 行
 *    （`__DSH_DSHA_DEVICE__`），把引擎侧可知的设备事实（dsh 引擎版本）交给浏览器半
 *    展示——与 directory-picker-auto 的后端广告行同构（结构化 index 注入，随 index
 *    到达，早于后续脚本行）。
 *
 * 口径（与 dshmarket 社区插件同构）：不覆写内置通用设置行，只做新增区块；
 * 关闭本插件（profile 层摘除本 insert 行）后区块消失，dsh 官方设置不受影响。
 */
import { createRequire } from 'node:module'
import { readFileSync } from 'node:fs'

export const name = 'android-settings'

/** 浏览器半读取的设备事实全局键（index-inject global 行名）。 */
export const DEVICE_KEY = '__DSH_DSHA_DEVICE__'

/** 引擎版本读取失败时的占位（诚实展示「未知」，不猜）。 */
const UNKNOWN = 'unknown'

/**
 * 解析当前组合里 dsh 引擎包的版本号：经 `@deepseek-ai/dsh/package.json` 的
 * require 解析拿真实版本，失败（旧宿主/无该依赖）返回占位——不猜版本。
 */
function engineVersion() {
  try {
    const require = createRequire(import.meta.url)
    const pkgPath = require.resolve('@deepseek-ai/dsh/package.json')
    const pkg = JSON.parse(readFileSync(pkgPath, 'utf8'))
    return typeof pkg.version === 'string' && pkg.version.length > 0 ? pkg.version : UNKNOWN
  } catch {
    return UNKNOWN
  }
}

/** 注入行的值：引擎侧可知的设备事实（JSON 可序列化，单次激活内固定）。 */
function deviceFacts() {
  return { engine: engineVersion(), plugin: 'android-settings' }
}

/**
 * 装配插件：注册 index-inject 监听器，把设备事实随每个 index 页面注入浏览器。
 * 监听器是注册副作用（ctx.on），Loader 卸载本插件时自动摘除。
 */
export function apply(ctx) {
  ctx.on('webserver/index-inject', (table) => {
    table.push({ kind: 'global', name: DEVICE_KEY, value: deviceFacts() })
  })
}
