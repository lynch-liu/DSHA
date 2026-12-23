#!/usr/bin/env node
// Rebuild evidence/S-1/webview-matrix/summary.json from the captured raw files.
// Usage: node summarize-matrix.mjs [path/to/webview-matrix]
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const here = path.dirname(fileURLToPath(import.meta.url))
const evidenceRoot = path.resolve(process.argv[2] ?? path.join(here, '..', '..', 'evidence', 'S-1', 'webview-matrix'))
const readJson = (p) => JSON.parse(fs.readFileSync(p, 'utf8'))
const rel = (p) => path.relative(evidenceRoot, p).replaceAll(path.sep, '/')

function compactMatrix(rawPath) {
  const raw = readJson(rawPath)
  return {
    raw: rel(rawPath),
    chromeVersion: raw.userAgent.match(/Chrome\/[\d.]+/)?.[0] ?? null,
    userAgent: raw.userAgent,
    viewport: raw.viewport,
    conditionCount: raw.summary.conditionCount,
    agreements: raw.summary.agreements,
    anomalies: raw.summary.anomalies,
    controlsPassed: raw.summary.controlsPassed,
    controlResults: raw.summary.controlResults,
    probeHealthy: raw.summary.probeHealthy,
    conditions: Object.fromEntries(raw.conditions.map((c) => [c.id, { direct: c.direct, atSupports: c.atSupports, agree: c.agree, expectationMet: c.expectationMet }])),
    renderApplied: Object.fromEntries(Object.entries(raw.render).filter(([, v]) => v && typeof v === 'object' && 'applied' in v).map(([k, v]) => [k, v.applied])),
    legacyTwoArgumentMisuse: raw.legacyTwoArgumentMisuse,
  }
}

const samples = [
  { name: 'api35-webview124', dir: '01-api35-webview124' },
  { name: 'api37-webview149', dir: '02-api37-webview149' },
].map(({ name, dir }) => {
  const rawPath = path.join(evidenceRoot, dir, 'matrix-matrix.json')
  const meta = readJson(path.join(evidenceRoot, dir, 'matrix-capture-meta.json'))
  return { name, url: meta.url, screenshot: rel(path.join(evidenceRoot, dir, 'probe-screen.png')), ...compactMatrix(rawPath) }
})

const narrowDir = path.join(evidenceRoot, '03-api37-narrow')
const narrowCases = fs.readdirSync(narrowDir, { withFileTypes: true }).filter((d) => d.isDirectory()).map((d) => d.name).sort()
const narrow = narrowCases.map((dir) => {
  const caseDir = path.join(narrowDir, dir)
  const rawPath = path.join(caseDir, 'matrix-matrix.json')
  const layout = readJson(path.join(caseDir, 'layout.json'))
  return {
    name: dir,
    wmSize: fs.readFileSync(path.join(caseDir, 'wm-size-after.txt'), 'utf8').trim(),
    wmDensity: fs.readFileSync(path.join(caseDir, 'wm-density-after.txt'), 'utf8').trim(),
    screenshot: rel(path.join(caseDir, 'probe-screen.png')),
    ...compactMatrix(rawPath),
    layout: {
      raw: rel(path.join(caseDir, 'layout.json')),
      innerWidth: layout.innerWidth,
      innerHeight: layout.innerHeight,
      devicePixelRatio: layout.devicePixelRatio,
      document: layout.document,
      body: layout.body,
      horizontalOverflow: layout.horizontalOverflow,
      maxVisibleElementRight: layout.maxVisibleElementRight,
      elementsExceedingViewportRight: layout.elementsExceedingViewportRight,
      overlappingTopLevelBlocks: layout.overlappingTopLevelBlocks,
      verticalScrollExpectedAtNarrowHeight: layout.verticalScrollExpectedAtNarrowHeight,
    },
  }
})

const summary = {
  schema: 'dsh-s1-webview-matrix-summary/1',
  generatedAt: new Date().toISOString(),
  note: 'Derived from raw captures; not a product/D-4 verdict. See README.md for scope and missing samples.',
  samples,
  API37NarrowProbePageOnly: narrow,
}
fs.writeFileSync(path.join(evidenceRoot, 'summary.json'), JSON.stringify(summary, null, 2) + '\n')
console.log(`wrote ${rel(path.join(evidenceRoot, 'summary.json'))}: ${samples.length} samples, ${narrow.length} narrow cases`)
