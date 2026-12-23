#!/usr/bin/env node
// Read layout facts from an already-open probe page through its WebView CDP socket.
// Usage: node layout-metrics.mjs <httpBase> <wsPath> <outputJson>
import fs from 'node:fs'

const [httpBase, wsPath, outPath] = process.argv.slice(2)
if (!httpBase || !wsPath || !outPath) {
  console.error('usage: node layout-metrics.mjs <httpBase> <wsPath> <outputJson>')
  process.exit(2)
}
const ws = new WebSocket(`${httpBase.replace(/^http/, 'ws')}${wsPath}`)
await new Promise((resolve, reject) => {
  ws.addEventListener('open', resolve, { once: true })
  ws.addEventListener('error', () => reject(new Error('CDP websocket error')), { once: true })
})
const expression = `(() => {
  const de = document.documentElement, b = document.body;
  const describe = (el) => {
    const r = el.getBoundingClientRect(), cs = getComputedStyle(el);
    return { tag: el.tagName.toLowerCase(), id: el.id || null, left: r.left, top: r.top, right: r.right, bottom: r.bottom, width: r.width, height: r.height, scrollWidth: el.scrollWidth, clientWidth: el.clientWidth, whiteSpace: cs.whiteSpace, overflowWrap: cs.overflowWrap, wordBreak: cs.wordBreak };
  };
  const visible = [...b.querySelectorAll('*')].filter((el) => { const cs = getComputedStyle(el), r = el.getBoundingClientRect(); return cs.display !== 'none' && cs.visibility !== 'hidden' && r.width > 0 && r.height > 0; });
  const blocks = ['h1', 'p', 'pre'].map((selector) => document.querySelector(selector)).filter(Boolean).map(describe);
  const overlaps = [];
  for (let i = 0; i < blocks.length; i++) for (let j = i + 1; j < blocks.length; j++) {
    const a = blocks[i], c = blocks[j];
    const x = Math.min(a.right, c.right) - Math.max(a.left, c.left), y = Math.min(a.bottom, c.bottom) - Math.max(a.top, c.top);
    if (x > 0.5 && y > 0.5) overlaps.push([a.tag, c.tag]);
  }
  return {
    url: location.href,
    innerWidth, innerHeight, devicePixelRatio,
    document: { clientWidth: de.clientWidth, scrollWidth: de.scrollWidth, clientHeight: de.clientHeight, scrollHeight: de.scrollHeight },
    body: { clientWidth: b.clientWidth, scrollWidth: b.scrollWidth, clientHeight: b.clientHeight, scrollHeight: b.scrollHeight },
    horizontalOverflow: de.scrollWidth > de.clientWidth,
    maxVisibleElementRight: Math.max(...visible.map((el) => el.getBoundingClientRect().right)),
    elementsExceedingViewportRight: visible.filter((el) => el.getBoundingClientRect().right > de.clientWidth + 0.5).map(describe),
    topLevelBlocks: blocks,
    overlappingTopLevelBlocks: overlaps,
    verticalScrollExpectedAtNarrowHeight: de.scrollHeight > de.clientHeight,
  };
})()`
let result
try {
  const reply = await new Promise((resolve, reject) => {
    ws.addEventListener('message', (event) => {
      const message = JSON.parse(String(event.data))
      if (message.id === 1) resolve(message)
    })
    ws.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression, returnByValue: true } }))
  })
  if (reply.error || reply.result?.exceptionDetails) throw new Error(JSON.stringify(reply.error ?? reply.result.exceptionDetails))
  const value = reply.result.result.value
  result = typeof value === 'string' ? JSON.parse(value) : value
  fs.writeFileSync(outPath, JSON.stringify({ capturedAt: new Date().toISOString(), ...result }, null, 2) + '\n')
  console.log(JSON.stringify(result, null, 2))
} finally {
  ws.close()
}
