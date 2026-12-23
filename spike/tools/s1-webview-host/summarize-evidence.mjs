#!/usr/bin/env node
// Aggregate the raw CDP JSONL transcripts captured by cdp.mjs into one compact,
// reviewable JSON file. Network failures are classified by CDP errorText and by
// whether the browser marked the request canceled; HTTP status comes from
// Network.responseReceived. Console text is kept verbatim (truncated at 1200 chars).
//
// Usage: node summarize-evidence.mjs <evidence-dir>
import fs from 'node:fs'
import path from 'node:path'

const dir = process.argv[2]
if (!dir) { console.error('usage: summarize-evidence.mjs <evidence-dir>'); process.exit(2) }
const out = {}
for (const file of fs.readdirSync(dir).filter(f => f.endsWith('-cdp-events.jsonl')).sort()) {
  const prefix = file.replace(/-cdp-events\.jsonl$/, '')
  const events = fs.readFileSync(path.join(dir, file), 'utf8').trim().split('\n').filter(Boolean).map(l => JSON.parse(l))
  const s = {
    events: events.length,
    methods: {},
    httpStatuses: {}, mimeTypes: {},
    requestUrls: [],
    loadingFailed: [], loadingFailedNotCanceled: [],
    console: [], exceptions: [], logEntries: [],
    websockets: [], webSocketFramesReceived: 0, webSocketHandshake: [],
  }
  const requestUrlById = new Map()
  for (const e of events) {
    const p = e.params ?? {}
    s.methods[e.method] = (s.methods[e.method] ?? 0) + 1
    if (e.method === 'Network.requestWillBeSent') {
      s.requestUrls.push({ url: p.request?.url, method: p.request?.method, type: p.type })
      requestUrlById.set(p.requestId, p.request?.url)
    }
    if (e.method === 'Network.responseReceived') {
      const st = String(p.response?.status)
      s.httpStatuses[st] = (s.httpStatuses[st] ?? 0) + 1
      const mt = p.response?.mimeType ?? 'unknown'
      s.mimeTypes[mt] = (s.mimeTypes[mt] ?? 0) + 1
    }
    if (e.method === 'Network.loadingFailed') {
      const f = { errorText: p.errorText, canceled: p.canceled === true, type: p.type, url: requestUrlById.get(p.requestId) ?? null }
      s.loadingFailed.push(f)
      if (f.canceled !== true) s.loadingFailedNotCanceled.push(f)
    }
    if (e.method === 'Runtime.consoleAPICalled') {
      const text = (p.args ?? []).map(a => a.value !== undefined ? String(a.value) : String(a.description ?? '')).join(' ')
      s.console.push({ type: p.type, length: text.length, text: text.slice(0, 1200) })
    }
    if (e.method === 'Runtime.exceptionThrown') s.exceptions.push((p.exceptionDetails?.exception?.description ?? p.exceptionDetails?.text ?? '').slice(0, 1200))
    if (e.method === 'Log.entryAdded') s.logEntries.push({ level: p.entry?.level, source: p.entry?.source, text: String(p.entry?.text ?? '').slice(0, 1200) })
    if (e.method === 'Network.webSocketCreated') s.websockets.push(p.url)
    if (e.method === 'Network.webSocketHandshakeResponseReceived') s.webSocketHandshake.push(p.response?.status)
    if (e.method === 'Network.webSocketFrameReceived') s.webSocketFramesReceived++
  }
  const probeFile = path.join(dir, `${prefix}-probe.json`)
  if (fs.existsSync(probeFile)) {
    const probe = JSON.parse(fs.readFileSync(probeFile, 'utf8'))
    s.probe = {
      href: probe.href, title: probe.title, readyState: probe.readyState, viewport: probe.viewport, platform: probe.platform,
      rootChildren: probe.rootChildren, rootInnerTextHead: probe.rootInnerText ? probe.rootInnerText.slice(0, 300) : null,
      dsh: probe.dsh, horizontalOverflow: probe.horizontalOverflow, css: probe.css, cssRendered: probe.cssRendered,
      navigation: probe.nav, resourceCount: probe.resources?.length,
      resourceTransferTotal: (probe.resources ?? []).reduce((a, r) => a + (r.transferSize ?? 0), 0),
    }
  }
  out[prefix] = s
}
fs.writeFileSync(path.join(dir, 'cdp-summary.json'), JSON.stringify(out, null, 2) + '\n')
for (const [k, s] of Object.entries(out)) {
  console.log(`${k}: events=${s.events} http=${JSON.stringify(s.httpStatuses)} loadingFailed=${s.loadingFailed.length} nonCanceled=${s.loadingFailedNotCanceled.length} console=${s.console.map(c => c.type).join(',')} exceptions=${s.exceptions.length} logEntries=${s.logEntries.length}`)
}
