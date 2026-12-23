#!/usr/bin/env node
// Minimal Chrome DevTools Protocol driver for the S-1 WebView smoke.
// No third-party dependencies: Node >= 22 global WebSocket + fetch are enough.
//
// Usage:
//   node cdp.mjs list <httpBase>                       -> GET /json/list pretty
//   node cdp.mjs capture <httpBase> <wsPath> <outPrefix> <url> [settleMs] [--eval "js"]
//
// capture: attaches to the live page target, enables Runtime/Log/Network/Page,
// navigates to <url>, records every CDP event as a JSONL line, then evaluates
// the probe expression and writes the result as JSON. Screenshots are taken by
// adb in the caller, not here.
import fs from 'node:fs'

const [mode, httpBase, ...rest] = process.argv.slice(2)
if (mode === 'list') {
  const res = await fetch(`${httpBase}/json/list`)
  const text = await res.text()
  console.log(`GET ${httpBase}/json/list -> HTTP ${res.status}`)
  console.log(text)
  process.exit(0)
}
if (mode === 'version') {
  const res = await fetch(`${httpBase}/json/version`)
  console.log(`GET ${httpBase}/json/version -> HTTP ${res.status}`)
  console.log(await res.text())
  process.exit(0)
}
if (mode !== 'capture') {
  console.error('unknown mode')
  process.exit(2)
}
const [wsPath, outPrefix, url, settleArg, ...flags] = rest
const settleMs = Number(settleArg ?? 8000)
if (!wsPath || !outPrefix || !url) {
  console.error('usage: capture <httpBase> <wsPath> <outPrefix> <url> [settleMs]')
  process.exit(2)
}
const wsUrl = `${httpBase.replace(/^http/, 'ws')}${wsPath}`
const eventsPath = `${outPrefix}-cdp-events.jsonl`
const eventsFh = fs.openSync(eventsPath, 'w')
const pending = new Map()
let nextId = 1
const ws = new WebSocket(wsUrl)
const opened = new Promise((resolve, reject) => {
  ws.addEventListener('open', resolve, { once: true })
  ws.addEventListener('error', (e) => reject(new Error(`websocket error: ${e.message ?? 'unknown'}`)), { once: true })
})
ws.addEventListener('message', (ev) => {
  const msg = JSON.parse(typeof ev.data === 'string' ? ev.data : Buffer.from(ev.data).toString('utf8'))
  if (msg.id !== undefined) {
    const p = pending.get(msg.id)
    if (p) { pending.delete(msg.id); if (msg.error) p.reject(new Error(JSON.stringify(msg.error))); else p.resolve(msg.result) }
    return
  }
  fs.writeSync(eventsFh, JSON.stringify({ t: new Date().toISOString(), ...msg }) + '\n')
})
function send(method, params = {}) {
  const id = nextId++
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params }))
  })
}
const sleep = (ms) => new Promise(r => setTimeout(r, ms))
await opened
await send('Runtime.enable')
await send('Log.enable')
await send('Network.enable')
await send('Page.enable')
// Let the enable notifications flush before navigating.
await sleep(300)
await send('Page.navigate', { url })
await sleep(settleMs)

const probe = `(() => {
  const root = document.getElementById('root');
  const all = [...document.querySelectorAll('*')];
  const visible = all.filter(el => { const r = el.getBoundingClientRect(); const cs = getComputedStyle(el); return r.width > 0 && r.height > 0 && cs.visibility !== 'hidden' && cs.display !== 'none'; });
  const overflow = visible.filter(el => el.scrollWidth > el.clientWidth + 1 && el.clientWidth > 0).slice(0, 20).map(el => ({ tag: el.tagName, cls: String(el.className).slice(0, 60), scrollWidth: el.scrollWidth, clientWidth: el.clientWidth, text: (el.textContent || '').trim().slice(0, 60) }));
  return {
    href: location.href,
    title: document.title,
    readyState: document.readyState,
    viewport: { innerWidth, innerHeight, devicePixelRatio, screenW: screen.width, screenH: screen.height },
    ua: navigator.userAgent,
    platform: navigator.platform,
    languages: navigator.languages,
    rootChildren: root ? root.children.length : -1,
    rootInnerText: root ? root.innerText.slice(0, 2000) : null,
    bodyInnerText: document.body ? document.body.innerText.slice(0, 2000) : null,
    domSummary: visible.slice(0, 40).map(el => ({ tag: el.tagName, cls: String(el.className).slice(0, 70), w: Math.round(el.getBoundingClientRect().width), h: Math.round(el.getBoundingClientRect().height), text: (el.textContent || '').trim().slice(0, 80) })),
    horizontalOverflow: { docScrollWidth: document.documentElement.scrollWidth, docClientWidth: document.documentElement.clientWidth, bodyScrollWidth: document.body ? document.body.scrollWidth : -1, innerWidth, overflowElements: overflow },
    styles: root ? [...root.querySelectorAll('*')].slice(0, 15).map(el => { const cs = getComputedStyle(el); const r = el.getBoundingClientRect(); return { tag: el.tagName, cls: String(el.className).slice(0, 50), color: cs.color, fontSize: cs.fontSize, fontFamily: cs.fontFamily.slice(0, 60), bg: cs.backgroundColor, rect: [Math.round(r.x), Math.round(r.y), Math.round(r.width), Math.round(r.height)] } }) : [],
    resources: performance.getEntriesByType('resource').map(r => ({ name: r.name, initiatorType: r.initiatorType, duration: Math.round(r.duration), transferSize: r.transferSize, encodedBodySize: r.encodedBodySize, decodedBodySize: r.decodedBodySize })),
    nav: performance.getEntriesByType('navigation').map(n => ({ name: n.name, domContentLoaded: Math.round(n.domContentLoadedEventEnd), load: Math.round(n.loadEventEnd), responseStatus: n.responseStatus })),
    dsh: { hasModuleLoader: '__ModuleLoader__' in window, hasBoot: '__DSH_BOOT__' in window, hasBootReady: '__DSH_BOOT_READY__' in window, hasTransport: '__DSH_TRANSPORT__' in window, hasDesktopBoot: 'dshDesktopBoot' in window },
    localKeys: (() => { try { return Object.keys(localStorage) } catch (e) { return String(e) } })(),
    // CSS.supports: selector() takes one selector argument, not a second value.
    css: { supportsCornerShape: CSS.supports('corner-shape', 'round'), supportsAutospace: CSS.supports('text-autospace', 'normal'), supportsNesting: CSS.supports('selector(&)'), supportsNestingDescendant: CSS.supports('selector(& .child)'), supportsHas: CSS.supports('selector(:has(*))'), supportsHasChild: CSS.supports('selector(:has(> img))'), supportsContainerQueries: CSS.supports('container-type', 'inline-size'), supportsSubgrid: CSS.supports('grid-template-columns', 'subgrid'), supportsDvh: CSS.supports('height', '100dvh'), supportsSvh: CSS.supports('height', '100svh'), supportsBackdrop: CSS.supports('backdrop-filter', 'blur(1px)'), supportsColorMix: CSS.supports('color', 'color-mix(in srgb, red 50%, blue)'), supportsAnchorPositioning: CSS.supports('anchor-name', '--a') },
    // Independent second method: let Chromium parse real rules and lay out a
    // temporary DOM subtree, then read computed styles. Every rule uses a fresh
    // unique id; the style and nodes are removed before the probe returns.
    cssRendered: (() => {
      const tag = 's1css' + Date.now();
      const style = document.createElement('style');
      style.textContent = [
        '#' + tag + '-has:has(> .' + tag + '-child) { outline-style: solid; outline-width: 1px; }',
        '#' + tag + '-has:has(> .' + tag + '-absent) { outline-color: rgb(255, 0, 0); }',
        '#' + tag + '-nest { color: rgb(1, 2, 3); & .' + tag + '-nest-child { color: rgb(4, 5, 6); } }',
        '#' + tag + '-match { container-type: inline-size; width: 200px; }',
        '#' + tag + '-match .' + tag + '-cq-child { color: rgb(7, 8, 9); }',
        '@container (min-width: 150px) { #' + tag + '-match .' + tag + '-cq-child { color: rgb(10, 20, 30); } }',
      ].join('\\n');
      const wrap = document.createElement('div');
      wrap.innerHTML = '<div id="' + tag + '-has"><span class="' + tag + '-child"></span></div>'
        + '<div id="' + tag + '-nest"><span class="' + tag + '-nest-child">x</span></div>'
        + '<div id="' + tag + '-match"><span class="' + tag + '-cq-child">x</span></div>';
      document.head.appendChild(style);
      document.body.appendChild(wrap);
      try {
        const hasStyle = getComputedStyle(document.getElementById(tag + '-has'));
        const nestStyle = getComputedStyle(wrap.querySelector('.' + tag + '-nest-child'));
        const cqStyle = getComputedStyle(wrap.querySelector('.' + tag + '-cq-child'));
        return {
          ruleCount: style.sheet ? style.sheet.cssRules.length : -1,
          hasPositiveOutlineStyle: hasStyle.outlineStyle,
          hasMatched: hasStyle.outlineStyle === 'solid',
          hasNegativeOutlineColor: hasStyle.outlineColor,
          hasNegativeNotApplied: hasStyle.outlineColor !== 'rgb(255, 0, 0)',
          nestingChildColor: nestStyle.color,
          nestingApplied: nestStyle.color === 'rgb(4, 5, 6)',
          containerQueryChildColor: cqStyle.color,
          containerQueryApplied: cqStyle.color === 'rgb(10, 20, 30)',
        };
      } finally {
        wrap.remove();
        style.remove();
      }
    })(),
  };
})()`
const evalRes = await send('Runtime.evaluate', { expression: probe, returnByValue: true, awaitPromise: true })
if (evalRes.exceptionDetails) {
  console.error('probe exception: ' + JSON.stringify(evalRes.exceptionDetails).slice(0, 1000))
}
const result = evalRes.result?.value
fs.writeFileSync(`${outPrefix}-probe.json`, JSON.stringify(result, null, 2) + '\n')

// Optional extra evaluation expressions: --eval "<label>=<expr>" repeatable.
for (const flag of flags) {
  if (flag.startsWith('--eval=')) {
    const expr = flag.slice(7)
    const r = await send('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true })
    console.log('EVAL ' + expr.slice(0, 80) + ' => ' + JSON.stringify(r.result?.value ?? r.exceptionDetails ?? r).slice(0, 4000))
  }
}
await sleep(100)
const byMethod = {}
for (const line of fs.readFileSync(eventsPath, 'utf8').trim().split('\n').filter(Boolean)) {
  const m = JSON.parse(line).method ?? 'result'
  byMethod[m] = (byMethod[m] ?? 0) + 1
}
console.log('CDP events by method: ' + JSON.stringify(byMethod))
console.log('probe written: ' + `${outPrefix}-probe.json`)
console.log('summary: title=' + JSON.stringify(result?.title) + ' readyState=' + result?.readyState + ' rootChildren=' + result?.rootChildren + ' viewport=' + JSON.stringify(result?.viewport) + ' desktopBoot=' + result?.dsh?.hasDesktopBoot + ' moduleLoader=' + result?.dsh?.hasModuleLoader)
console.log('rootInnerText: ' + JSON.stringify(result?.rootInnerText))
fs.closeSync(eventsFh)
ws.close()
process.exit(0)
