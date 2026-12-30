// Probe: extract text/content-desc nodes from a uiautomator dump XML (attribute-order safe).
import fs from 'node:fs';
const file = process.argv[2];
const s = fs.readFileSync(file, 'utf8');
const attr = (tag, name) => (tag.match(new RegExp(name + '="([^"]*)"')) || [])[1] || '';
const rows = [];
for (const tag of s.matchAll(/<node[^>]*>/g)) {
  const t = attr(tag[0], 'text');
  const d = attr(tag[0], 'content-desc');
  const rid = attr(tag[0], 'resource-id').split('/').pop();
  if (t || d) rows.push((rid || '-') + ' | ' + (t || d));
}
console.log(rows.slice(0, 80).join('\n'));
console.log('TOTAL_TEXT_NODES', rows.length);
