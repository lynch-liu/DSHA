// util.mjs — 引擎通用工具（零依赖，仅 Node 内置）
import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname } from 'node:path';

export function nowIso() {
  return new Date().toISOString();
}

export function newRunId() {
  const d = new Date();
  const p = (n) => String(n).padStart(2, '0');
  const stamp = `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}${p(d.getSeconds())}`;
  const rand = Math.random().toString(36).slice(2, 8);
  return `${stamp}-${rand}`;
}

export function ensureDir(p) {
  mkdirSync(p, { recursive: true });
}

export function writeJson(p, obj) {
  ensureDir(dirname(p));
  writeFileSync(p, JSON.stringify(obj, null, 2) + '\n', 'utf8');
}

export function writeText(p, text) {
  ensureDir(dirname(p));
  writeFileSync(p, text, 'utf8');
}

export function elapsedMs(t0) {
  return Math.max(0, Math.round(performance.now() - t0));
}

export function sleep(ms) {
  return new Promise((r) => setTimeout(r, ms));
}
