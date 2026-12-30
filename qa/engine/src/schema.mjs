// schema.mjs — JSON Schema 子集校验器（QA-T2 自包含版，语义与 tools/audit-matrix.mjs 内置校验器一致）
//
// 支持 spec-schema.json 用到的关键字：type/enum/required/properties/additionalProperties/
// items/pattern/minItems/minLength/minProperties/minimum/oneOf/allOf/if-then/const/$ref。
// 不支持的 schema 关键字显式抛错，不静默放过（与 QA-T1 冻结口径一致）。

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
  if (schema.enum !== undefined && !schema.enum.some((e) => JSON.stringify(e) === JSON.stringify(instance))) {
    errors.push(`${path}: ${JSON.stringify(instance)} 不在 enum [${schema.enum.map((e) => JSON.stringify(e)).join(', ')}]`);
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
    const pass = schema.oneOf.map((sub) => {
      const e = [];
      validateAgainst(sub, instance, path, e, defs);
      return e;
    });
    const okCount = pass.filter((e) => e.length === 0).length;
    if (okCount !== 1) {
      errors.push(`${path}: oneOf 命中 ${okCount} 个分支（应为恰好 1）`);
    }
  }
}

// validate(schema, doc) → errors[]；schema 关键字不支持时抛错（与 audit-matrix --spec 同口径）
export function validate(schema, doc) {
  const errors = [];
  validateAgainst(schema, doc, '(root)', errors, schema);
  return errors;
}
