// T101-PREP 验证脚本（主机侧，静态组合层，不求值 !!js）：
// 解析 dump-config.out 全部行（含组内嵌行，按缩进识别），对照
// files/bundles/dsh-mobile/cordis.patch.yml 的禁用目标清单，断言每行组合后的
// 最终 disabled 为布尔 true（web-runtime 断言 config.openBrowser === false）。
// preset-* 行的 config.plugins 内嵌行是插件配置数据而非树组，id 补丁不可达 →
// 单列为 KNOWN GAP（README §4/§5）。
// 用法: node verify-dump.mjs <dump-config.out>  （全部通过时 exit 0）
import { readFileSync } from 'node:fs'

const file = process.argv[2]
const lines = readFileSync(file, 'utf8').split(/\r?\n/)

const targets = [
  'web-runtime', 'open-in-app', 'ui-open-in-app', 'ui-file-actions', 'shared-texture',
  'terminal-controller', 'ui-sidebar-terminal', 'schedule', 'ui-schedule', 'otel',
  'session-telemetry-otel', 'desktop-product-telemetry', 'product-analytics',
  'session-log-deepseek', 'plugin-package-inventory-deepseek',
  'cua-runtime', 'cua-provider-registry', 'frame-forwarding', 'app-cast', 'cua-animations',
  'ui-cua', 'cua-macos', 'cua-windows', 'office-kit', 'skill-office', 'ui-sidebar-documentpreview',
  'mcp-manager', 'mcp-account', 'mcp-resources', 'harness-dev-context', 'client-hmr',
  'ui-directory-picker-native', 'bash-sandbox', 'pwsh-sandbox', 'tool-bash',
]
const presetEmbedded = new Set(['tool-bash', 'tool-schedule', 'tool-document'])

/** @type {{id:string, indent:number, disabled?:string, openBrowser?:string, owner?:string, parent?:string}[]} */
const rows = []
const stack = []
let owner = null
for (const line of lines) {
  if (line.startsWith('# ==')) { owner = line.slice(4).trim(); continue }
  const m = /^(\s*)- id: (\S+)\s*$/.exec(line)
  if (m) {
    const indent = m[1].length
    while (stack.length && stack[stack.length - 1].indent >= indent) stack.pop()
    const row = { id: m[2], indent, owner, parent: stack.length ? stack[stack.length - 1].id : null }
    rows.push(row); stack.push(row)
    continue
  }
  const km = /^(\s+)(disabled|openBrowser): (.*)$/.exec(line)
  if (!km) continue
  const keyIndent = km[1].length
  // renderConfigDump 可能把组行的 disabled 渲染在其 config 列表之后——按缩进回退栈定位归属行
  while (stack.length && stack[stack.length - 1].indent + 2 !== keyIndent) {
    if (stack[stack.length - 1].indent + 2 < keyIndent) break // config 内键（如 openBrowser）留给父行处理
    stack.pop()
  }
  const cur = stack[stack.length - 1]
  if (!cur) continue
  if (km[2] === 'disabled' && cur.indent + 2 === keyIndent) cur.disabled = km[3].trim()
  if (km[2] === 'openBrowser' && cur.indent === 0) cur.openBrowser = km[3].trim()
}

const hits = id => rows.filter(r => r.id === id)
let fail = 0
const out = []
for (const id of targets) {
  const all = hits(id)
  if (all.length === 0) { out.push(`MISSING  ${id}`); fail++; continue }
  if (id === 'web-runtime') {
    const top = all.find(r => r.indent === 0)
    if (top && top.openBrowser === 'false') out.push(`OK       ${id}  openBrowser: false (config 整段重述)`)
    else { out.push(`BAD      ${id}  openBrowser=${top?.openBrowser}`); fail++ }
    continue
  }
  const good = all.find(r => r.disabled === 'true')
  if (good) {
    const ownerNote = good.owner?.includes('dsh-mobile') ? 'owner含dsh-mobile' : `owner=${good.owner}`
    out.push(`OK       ${id}  disabled:true (${good.indent === 0 ? 'top-level' : `嵌套于 ${good.parent}`}; ${ownerNote})`)
  } else {
    out.push(`BAD      ${id}  最终 disabled 值: ${all.map(r => `${r.indent === 0 ? 'top' : 'nested@' + r.parent}=${r.disabled}`).join(', ')}`)
    fail++
  }
}
console.log(out.join('\n'))

console.log('\n--- preset 行 config.plugins 内嵌 tools 行（顶层 id 补丁不可达，KNOWN GAP）---')
// t11 新增：该 GAP 的正式断言（方案 A 落地后 preset 内嵌条目必须可达/被摘除）。
const gapRemoved = {
  'preset-standard': ['tool-bash', 'tool-schedule', 'tool-document'],
  'preset-ptc': ['tool-bash', 'tool-schedule', 'tool-document'],
  'preset-cordis': ['tool-bash', 'tool-schedule'],
  'preset-minimal': ['terminal-bash', 'persistent-bash'],
}
const gapKept = {
  'preset-standard': ['persona', 'tool-fs', 'tool-web', 'tool-subagent'],
  'preset-ptc': ['persona', 'tool-fs', 'tool-registry-ptc'],
  'preset-cordis': ['persona', 'tool-fs', 'tool-cordis'],
  'preset-minimal': ['persona', 'tool-fs', 'persistent-shell'],
}
let gapChecks = 0
for (const [preset, removed] of Object.entries(gapRemoved)) {
  const nestedIds = new Set(rows.filter(r => r.parent === preset).map(r => r.id))
  for (const id of removed) {
    gapChecks++
    if (nestedIds.has(id)) { console.log(`BAD      ${preset}/${id} 仍存在于 config.plugins（方案 A 未生效）`); fail++ }
    else console.log(`OK       ${preset}/${id} 已从 config.plugins 摘除`)
  }
  for (const id of gapKept[preset]) {
    gapChecks++
    if (!nestedIds.has(id)) { console.log(`BAD      ${preset}/${id} 丢失——整段重述误伤可用工具面`); fail++ }
    else console.log(`OK       ${preset}/${id} 保留`)
  }
}
console.log('\n注：dump 在 win32 主机上生成。嵌套 `disabled: !!js process.platform === \'win32\'` 行在安卓上求值为 false（=启用），这正是 §4 记录的补丁不可达风险；布尔 true 的行不受平台影响。')

console.log(`\nRESULT: ${fail === 0 ? 'ALL PASS' : fail + ' FAILURES'} / ${targets.length} targets + ${gapChecks} gap assertions`)
process.exit(fail === 0 ? 0 : 1)
