#!/usr/bin/env node
// audit-matrix.mjs — DSHA 测试体系审计工具（QA-T1 骨架）
//
// 用法：
//   node tools/audit-matrix.mjs                       # 审计 repo/qa/matrix/prd-traceability.json
//   node tools/audit-matrix.mjs --matrix <path>       # 指定矩阵文件
//   node tools/audit-matrix.mjs --spec <file.yml>     # 对用例 YAML 做 schema 校验（可重复）
//
// 审计三类问题（R9：矩阵是唯一事实源）：
//   1. orphan_fr    —— FR 条目 cases 为空（尚无用例覆盖）
//   2. orphan_case   —— specs 中存在、但没有任何 FR.cases 引用的用例（矩阵未收录）
//   3. broken_ref    —— 双向引用失效：FR.cases 指向不存在的用例 / specs.fr 指向不存在的 FR
//
// 退出码：0 = 无问题；1 = 发现问题（供 CI 门禁）。
// 说明：本工具零依赖；--spec 模式内置 YAML 子集解析器与 JSON Schema 子集校验器，
//       支持 spec-schema.json 用到的关键字（type/enum/required/properties/
//       additionalProperties/items/pattern/minItems/minLength/minProperties/
//       minimum/oneOf/allOf/if-then/const）。不支持的 schema 关键字会显式报错而非静默放过。

import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join, resolve } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const DEFAULT_MATRIX = join(here, '..', 'matrix', 'prd-traceability.json');
const DEFAULT_SCHEMA = join(here, 'spec-schema.json');

// ---------------------------------------------------------------- CLI

function parseArgs(argv) {
  const opts = { matrix: DEFAULT_MATRIX, specs: [], schema: DEFAULT_SCHEMA };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--matrix') opts.matrix = argv[++i];
    else if (a === '--spec') opts.specs.push(argv[++i]);
    else if (a === '--schema') opts.schema = argv[++i];
    else if (a === '--help' || a === '-h') {
      printUsage(); process.exit(0);
    } else {
      console.error(`未知参数：${a}（--help 查看用法）`);
      process.exit(2);
    }
  }
  return opts;
}

function printUsage() {
  console.log(`audit-matrix.mjs — 矩阵审计 + 用例 schema 校验（零依赖）

用法：
  node tools/audit-matrix.mjs [--matrix <prd-traceability.json>] [--spec <spec.yml>]...

  --matrix  追溯矩阵（默认 repo/qa/matrix/prd-traceability.json）
  --spec    用例 YAML，可重复；按 spec-schema.json 校验
  --schema  JSON Schema（默认 tools/spec-schema.json）

审计三类问题：orphan_fr / orphan_case / broken_ref
退出码：0 无问题，1 发现问题`);
}

// ---------------------------------------------------------------- YAML 子集解析器
// 支持：嵌套 map、块序列（含 "- key: value" 内联 map）、行内数组 [a, b]、
//       标量（string/number/boolean/null）、单双引号、# 注释。够声明式用例用。

function stripComment(line) {
  let out = '', inS = false, inD = false;
  for (const ch of line) {
    if (ch === "'" && !inD) inS = !inS;
    else if (ch === '"' && !inS) inD = !inD;
    if (ch === '#' && !inS && !inD) break;
    out += ch;
  }
  return out.replace(/\s+$/, '');
}

function parseScalar(raw) {
  if (raw === '') return null;
  if (raw.length >= 2 && ((raw[0] === "'" && raw.endsWith("'")) || (raw[0] === '"' && raw.endsWith('"')))) {
    return raw.slice(1, -1).replace(/\\(.)/g, (_, c) => c === 'n' ? '\n' : c);
  }
  if (raw === 'true') return true;
  if (raw === 'false') return false;
  if (raw === 'null' || raw === '~') return null;
  if (/^-?\d+(\.\d+)?$/.test(raw)) return Number(raw);
  return raw;
}

function splitTopLevel(s, sep) {
  const parts = []; let depth = 0, cur = '', inS = false, inD = false;
  for (const ch of s) {
    if (ch === "'" && !inD) inS = !inS;
    else if (ch === '"' && !inS) inD = !inD;
    if (!inS && !inD) {
      if (ch === '[' || ch === '{') depth++;
      else if (ch === ']' || ch === '}') depth--;
      if (ch === sep && depth === 0) { parts.push(cur); cur = ''; continue; }
    }
    cur += ch;
  }
  parts.push(cur);
  return parts.map(p => p.trim()).filter(p => p !== '');
}

function parseInline(raw) {
  raw = raw.trim();
  if (raw.startsWith('[') && raw.endsWith(']')) {
    return splitTopLevel(raw.slice(1, -1), ',').map(parseScalar);
  }
  return parseScalar(raw);
}

function parseKeyPart(part) {
  const m = /^([^:]+):(?:\s+(.*))?$/.exec(part.trim());
  if (!m) return null;
  return [m[1].trim(), m[2] === undefined ? '' : m[2].trim()];
}

function parseYaml(text) {
  const rawLines = text.split(/\r?\n/);
  const lines = [];
  for (const l of rawLines) {
    const s = stripComment(l);
    if (s.trim() === '') continue;
    lines.push({ indent: s.length - s.trimStart().length, text: s.trim() });
  }
  let i = 0;
  function parseBlock(minIndent) {
    if (i >= lines.length) return null;
    const first = lines[i];
    if (first.text.startsWith('- ') || first.text === '-') {
      const seq = [];
      while (i < lines.length && lines[i].indent === first.indent && (lines[i].text.startsWith('- ') || lines[i].text === '-')) {
        const item = lines[i].text === '-' ? '' : lines[i].text.slice(2).trim();
        i++;
        if (item === '') {
          if (i < lines.length && lines[i].indent > first.indent) {
            seq.push(parseBlock(lines[i].indent));
          } else seq.push(null);
        } else {
          const kp = parseKeyPart(item);
          if (kp && kp[1] === '' && i < lines.length && lines[i].indent > first.indent) {
            const obj = {}; obj[kp[0]] = parseBlock(lines[i].indent); seq.push(obj);
          } else if (kp) {
            const obj = {}; obj[kp[0]] = parseInline(kp[1]);
            // "- key: value" 之后的更深缩进行继续并入同一内联 map
            while (i < lines.length && lines[i].indent > first.indent && !lines[i].text.startsWith('- ')) {
              const kp2 = parseKeyPart(lines[i].text);
              if (!kp2) throw new Error(`无法解析序列项续行：${lines[i].text}`);
              i++;
              if (kp2[1] === '') {
                if (i < lines.length && lines[i].indent > lines[i - 1].indent) {
                  obj[kp2[0]] = parseBlock(lines[i].indent);
                } else obj[kp2[0]] = null;
              } else {
                obj[kp2[0]] = parseInline(kp2[1]);
              }
            }
            seq.push(obj);
          } else {
            seq.push(parseInline(item));
          }
        }
      }
      return seq;
    }
    const obj = {};
    while (i < lines.length && lines[i].indent >= minIndent && !(lines[i].text.startsWith('- ') && lines[i].indent === minIndent)) {
      if (lines[i].text.startsWith('- ')) break;
      const kp = parseKeyPart(lines[i].text);
      if (!kp) throw new Error(`无法解析行：${lines[i].text}`);
      i++;
      if (kp[1] === '') {
        if (i < lines.length && lines[i].indent > lines[i - 1].indent) {
          obj[kp[0]] = parseBlock(lines[i].indent);
        } else obj[kp[0]] = null;
      } else {
        obj[kp[0]] = parseInline(kp[1]);
      }
    }
    return obj;
  }
  const result = parseBlock(lines.length ? lines[0].indent : 0);
  if (i !== lines.length) throw new Error('YAML 缩进不一致（存在无法归组的行）');
  return result;
}

// ---------------------------------------------------------------- JSON Schema 子集校验器

const SCHEMA_KEYWORDS = new Set([
  'type', 'enum', 'required', 'properties', 'additionalProperties',
  'items', 'pattern', 'minItems', 'minLength', 'minProperties', 'minimum',
  'oneOf', 'allOf', 'if', 'then', 'const', 'description', '$ref', '$id',
  '$schema', 'title', 'definitions',
]);

function typeOf(v) {
  if (v === null) return 'null';
  if (Array.isArray(v)) return 'array';
  return typeof v;
}

function checkPattern(pattern, value, path, errors) {
  try {
    if (!new RegExp(pattern).test(value)) errors.push(`${path}: 值 "${value}" 不匹配 pattern ${pattern}`);
  } catch {
    errors.push(`${path}: schema pattern 非法 ${pattern}`);
  }
}

function validateAgainst(schema, instance, path, errors, defs) {
  if (schema === true || schema === undefined) return;
  if (schema === false) { errors.push(`${path}: 该位置不允许任何值`); return; }
  for (const k of Object.keys(schema)) {
    if (!SCHEMA_KEYWORDS.has(k)) throw new Error(`校验器不支持 schema 关键字 "${k}"（spec-schema.json 请只用支持的子集）`);
  }
  if (schema.$ref) {
    const ref = schema.$ref.replace(/^#\//, '');
    const parts = ref.split('/');
    let cur = defs;
    for (const p of parts) cur = cur?.[p];
    if (cur === undefined) throw new Error(`$ref 无法解析：${schema.$ref}`);
    validateAgainst(cur, instance, path, errors, defs);
    return;
  }
  if (schema.const !== undefined && instance !== schema.const) {
    errors.push(`${path}: 期望 const ${JSON.stringify(schema.const)}，实际 ${JSON.stringify(instance)}`);
  }
  if (schema.enum !== undefined && !schema.enum.some(e => JSON.stringify(e) === JSON.stringify(instance))) {
    errors.push(`${path}: ${JSON.stringify(instance)} 不在 enum [${schema.enum.map(e => JSON.stringify(e)).join(', ')}]`);
  }
  if (schema.type !== undefined) {
    const t = typeOf(instance);
    const ok = Array.isArray(schema.type) ? schema.type.includes(t) : schema.type === t;
    if (!ok) errors.push(`${path}: 类型应为 ${schema.type}，实际 ${t}`);
  }
  if (schema.pattern !== undefined && typeof instance === 'string') checkPattern(schema.pattern, instance, path, errors);
  if (typeof instance === 'string' && schema.minLength !== undefined && instance.length < schema.minLength) {
    errors.push(`${path}: 长度 ${instance.length} < minLength ${schema.minLength}`);
  }
  if (typeof instance === 'number' && schema.minimum !== undefined && instance < schema.minimum) {
    errors.push(`${path}: ${instance} < minimum ${schema.minimum}`);
  }
  if (Array.isArray(instance)) {
    if (schema.minItems !== undefined && instance.length < schema.minItems) {
      errors.push(`${path}: 元素数 ${instance.length} < minItems ${schema.minItems}`);
    }
    if (schema.items !== undefined) {
      const itemSchema = Array.isArray(schema.items) ? schema.items[Math.min(instance.length, schema.items.length - 1)] : schema.items;
      instance.forEach((v, idx) => validateAgainst(itemSchema, v, `${path}[${idx}]`, errors, defs));
    }
  }
  if (instance && typeof instance === 'object' && !Array.isArray(instance)) {
    if (schema.minProperties !== undefined && Object.keys(instance).length < schema.minProperties) {
      errors.push(`${path}: 属性数 ${Object.keys(instance).length} < minProperties ${schema.minProperties}`);
    }
    if (schema.required !== undefined) {
      for (const r of schema.required) if (!(r in instance)) errors.push(`${path}: 缺少必填属性 "${r}"`);
    }
    if (schema.properties !== undefined) {
      for (const [k, sub] of Object.entries(schema.properties)) {
        if (k in instance) validateAgainst(sub, instance[k], `${path}.${k}`, errors, defs);
      }
    }
    if (schema.additionalProperties === false) {
      const allowed = schema.properties ? Object.keys(schema.properties) : [];
      for (const k of Object.keys(instance)) {
        if (!allowed.includes(k)) errors.push(`${path}.${k}: additionalProperties=false，不允许的属性`);
      }
    }
  }
  if (schema.allOf !== undefined) {
    for (const sub of schema.allOf) validateAgainst(sub, instance, path, errors, defs);
  }
  if (schema.if !== undefined) {
    const condErrors = [];
    validateAgainst(schema.if, instance, path, condErrors, defs);
    if (condErrors.length === 0 && schema.then !== undefined) validateAgainst(schema.then, instance, path, errors, defs);
  }
  if (schema.oneOf !== undefined) {
    const pass = schema.oneOf.map(sub => {
      const e = [];
      validateAgainst(sub, instance, path, e, defs);
      return e;
    });
    const okCount = pass.filter(e => e.length === 0).length;
    if (okCount !== 1) {
      errors.push(`${path}: oneOf 命中 ${okCount} 个分支（应为恰好 1）`);
    }
  }
}

// ---------------------------------------------------------------- 矩阵审计

function auditMatrix(matrix) {
  const problems = { orphan_fr: [], orphan_case: [], broken_ref: [] };
  const specs = matrix.specs || {};
  const frs = matrix.frs || {};

  if (typeof matrix !== 'object' || matrix === null || Array.isArray(matrix)) {
    return { problems, structureError: '矩阵根节点应为对象' };
  }
  for (const k of ['schema_version', 'updated', 'specs', 'frs']) {
    if (!(k in matrix)) return { problems, structureError: `矩阵缺少顶层字段 "${k}"` };
  }

  // 3a. FR.cases → 不存在的用例
  for (const [frId, fr] of Object.entries(frs)) {
    if (!fr || !Array.isArray(fr.cases)) {
      problems.broken_ref.push({ kind: 'fr_entry_malformed', fr: frId, detail: 'frs 条目缺少 cases 数组' });
      continue;
    }
    for (const c of fr.cases) {
      if (!Object.prototype.hasOwnProperty.call(specs, c)) {
        problems.broken_ref.push({ kind: 'fr_case_missing', fr: frId, case: c, detail: `FR 引用了不存在的用例 ${c}` });
      }
    }
    if (fr.cases.length === 0) {
      problems.orphan_fr.push({ fr: frId, title: fr.title ?? '', status: fr.status ?? '' });
    }
  }

  // 3b. specs.fr → 不存在的 FR
  for (const [specId, spec] of Object.entries(specs)) {
    if (!spec || !Array.isArray(spec.fr)) {
      problems.broken_ref.push({ kind: 'spec_entry_malformed', spec: specId, detail: 'specs 条目缺少 fr 数组' });
      continue;
    }
    for (const f of spec.fr) {
      if (!Object.prototype.hasOwnProperty.call(frs, f)) {
        problems.broken_ref.push({ kind: 'spec_fr_missing', spec: specId, fr: f, detail: `用例 ${specId} 引用了不存在的 FR ${f}` });
      }
    }
  }

  // 2. 孤儿用例：specs 中存在但无 FR 收录
  const referenced = new Set();
  for (const fr of Object.values(frs)) for (const c of fr?.cases ?? []) referenced.add(c);
  for (const specId of Object.keys(specs)) {
    if (!referenced.has(specId)) problems.orphan_case.push({ spec: specId, fr: (specs[specId]?.fr ?? []).join(',') || '(未声明 fr)' });
  }

  return { problems, structureError: null };
}

function fmtProblems(problems, structureError) {
  const lines = [];
  if (structureError) {
    lines.push(`[结构错误] ${structureError}`);
    return lines;
  }
  const sections = [
    ['orphan_fr（FR 无用例覆盖）', problems.orphan_fr.map(p => `  - ${p.fr}  ${p.title}${p.status ? `（status=${p.status}）` : ''}`)],
    ['orphan_case（用例无 FR 收录）', problems.orphan_case.map(p => `  - ${p.spec}${p.fr !== '(未声明 fr)' ? `  fr=${p.fr}` : ''}`)],
    ['broken_ref（双向引用失效）', problems.broken_ref.map(p => `  - [${p.kind}] ${p.detail}`)],
  ];
  let total = 0;
  for (const [title, items] of sections) {
    lines.push(`## ${title}（${items.length}）`);
    if (items.length === 0) lines.push('  （无）');
    else lines.push(...items);
    total += items.length;
  }
  lines.push('');
  lines.push(total === 0
    ? '结论：矩阵审计通过 —— 无孤儿 FR / 孤儿用例 / 失效引用。'
    : `结论：矩阵审计发现 ${total} 处问题（orphan_fr=${problems.orphan_fr.length}，orphan_case=${problems.orphan_case.length}，broken_ref=${problems.broken_ref.length}）。按 R9 修复：补用例映射或清理失效条目，变更登记 KANBAN §4。`);
  return lines;
}

// ---------------------------------------------------------------- main

const opts = parseArgs(process.argv.slice(2));

let exitCode = 0;

// 矩阵审计
const matrixPath = resolve(opts.matrix);
let matrix;
try {
  matrix = JSON.parse(readFileSync(matrixPath, 'utf8'));
} catch (e) {
  console.error(`[矩阵读取失败] ${matrixPath}: ${e.message}`);
  process.exit(2);
}
const { problems, structureError } = auditMatrix(matrix);
if (structureError) {
  console.error(`[矩阵结构错误] ${structureError}`);
  process.exit(2);
}
console.log(`矩阵审计：${matrixPath}`);
console.log(fmtProblems(problems, structureError).join('\n'));
if (problems.orphan_fr.length + problems.orphan_case.length + problems.broken_ref.length > 0) exitCode = 1;

// 用例 schema 校验
if (opts.specs.length > 0) {
  const schema = JSON.parse(readFileSync(opts.schema, 'utf8'));
  for (const specPath of opts.specs) {
    let yamlText;
    try {
      yamlText = readFileSync(specPath, 'utf8');
    } catch (e) {
      console.error(`[用例读取失败] ${specPath}: ${e.message}`);
      exitCode = 2;
      continue;
    }
    let doc;
    try {
      doc = parseYaml(yamlText);
    } catch (e) {
      console.error(`[用例解析失败] ${specPath}: ${e.message}`);
      exitCode = 2;
      continue;
    }
    const errors = [];
    try {
      validateAgainst(schema, doc, specPath, errors, schema);
    } catch (e) {
      console.error(`[schema 校验器错误] ${specPath}: ${e.message}`);
      exitCode = 2;
      continue;
    }
    if (errors.length === 0) {
      console.log(`[schema 通过] ${specPath}（id=${doc.id}，layer=${doc.layer}，surface=${doc.surface}，${doc.steps.length} 步）`);
    } else {
      console.error(`[schema 失败] ${specPath}`);
      for (const err of errors) console.error(`  - ${err}`);
      exitCode = 1;
    }
  }
}

process.exit(exitCode);
