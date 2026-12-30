// spec.mjs — 用例加载 + schema 校验（QA-T2）
//
// 依赖 QA-T1 冻结的 tools/spec-schema.json：加载 YAML 子集 → 按 schema 校验。
// 校验失败 = 结构错误（退出码 2），引擎拒绝执行非法用例（R1：用例是数据）。
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { parseYaml } from './yaml.mjs';
import { validate } from './schema.mjs';

export class UsageError extends Error {
  constructor(msg) { super(msg); this.name = 'UsageError'; }
}

export class SpecError extends Error {
  constructor(path, errors) {
    super(`用例未通过 schema 校验：${path}`);
    this.name = 'SpecError';
    this.path = path;
    this.errors = errors;
  }
}

// loadSpecFile(path, schemaPath) → { doc, path }；读取/解析/校验失败抛 UsageError / SpecError
export function loadSpecFile(path, schemaPath) {
  let text;
  try {
    text = readFileSync(path, 'utf8');
  } catch (e) {
    throw new UsageError(`用例读取失败 ${path}: ${e.message}`);
  }
  let doc;
  try {
    doc = parseYaml(text);
  } catch (e) {
    throw new UsageError(`用例解析失败 ${path}: ${e.message}`);
  }
  let schema;
  try {
    schema = JSON.parse(readFileSync(schemaPath, 'utf8'));
  } catch (e) {
    throw new UsageError(`schema 读取失败 ${schemaPath}: ${e.message}`);
  }
  let errors;
  try {
    errors = validate(schema, doc);
  } catch (e) {
    throw new UsageError(`schema 校验器错误 ${schemaPath}: ${e.message}`);
  }
  if (errors.length > 0) throw new SpecError(path, errors);
  return { doc, path: resolve(path) };
}

// stepTimeout(caseSpec, step) → 生效超时（秒）：step.timeout > step.params.timeout_ms > case.timeout > 默认 30
export function stepTimeout(caseSpec, step) {
  if (typeof step.timeout === 'number') return step.timeout;
  if (step.params && typeof step.params.timeout_ms === 'number') return step.params.timeout_ms / 1000;
  if (typeof caseSpec.timeout === 'number') return caseSpec.timeout;
  return 30;
}
