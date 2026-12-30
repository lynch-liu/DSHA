// yaml.mjs — YAML 子集解析器（QA-T2 自包含版，语义与 tools/audit-matrix.mjs 内置解析器一致）
//
// 支持：嵌套 map、块序列（含 "- key: value" 内联 map）、行内数组 [a, b]、
//       标量（string/number/boolean/null）、单双引号、# 注释。
// 口径（QA-T1 冻结）：声明式用例不涉及锚点/多行字符串，故无需完整 YAML 库。
// 零依赖；如未来用例需要完整 YAML 语义，先报队长扩 schema/解析器，勿在用例里绕。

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
  if (raw.length >= 2 && raw[0] === "'" && raw.endsWith("'")) {
    // YAML 单引号标量：字面量——反斜杠原样保留（webview_url_regex 等正则 expect 依赖此口径），仅 '' 转义为 '
    return raw.slice(1, -1).replace(/''/g, "'");
  }
  if (raw.length >= 2 && raw[0] === '"' && raw.endsWith('"')) {
    return raw.slice(1, -1).replace(/\\(.)/g, (_, c) => (c === 'n' ? '\n' : c));
  }
  if (raw === 'true') return true;
  if (raw === 'false') return false;
  if (raw === 'null' || raw === '~') return null;
  if (/^-?\d+(\.\d+)?$/.test(raw)) return Number(raw);
  return raw;
}

function splitTopLevel(s, sep) {
  const parts = [];
  let depth = 0, cur = '', inS = false, inD = false;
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
  return parts.map((p) => p.trim()).filter((p) => p !== '');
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

export function parseYaml(text) {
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
            const obj = {};
            obj[kp[0]] = parseBlock(lines[i].indent);
            seq.push(obj);
          } else if (kp) {
            const obj = {};
            obj[kp[0]] = parseInline(kp[1]);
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
