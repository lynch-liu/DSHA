// Probe: tap the node whose text/desc matches argv[2], then dump and print text nodes.
import fs from 'node:fs';
import { execSync } from 'node:child_process';
const serial = process.argv[2];
const target = process.argv[3];
const adb = (a) => execSync(`adb -s ${serial} shell ${a}`, { encoding: 'utf8' }).trim();
adb('uiautomator dump /sdcard/q.xml');
const tmp = 'C:\\LOCAL\\DSHA\\repo\\qa\\reports\\_adb-tmp.xml';
execSync(`adb -s ${serial} pull /sdcard/q.xml "${tmp}"`);
const s = fs.readFileSync(tmp, 'utf8');
// only the raw xml is pulled; write to file for reuse
fs.writeFileSync(process.argv[4] || 'reports/_tap-dump.xml', s);
const nodes = [...s.matchAll(/<node[^>]*>/g)].map((t) => t[0]);
const hit = nodes.find((t) => {
  const a = (n, k) => (t.match(new RegExp(k + '="([^"]*)"')) || [])[1] || '';
  return a(t, 'text').includes(target) || a(t, 'content-desc').includes(target);
});
if (!hit) { console.log('NODE_NOT_FOUND'); process.exit(1); }
const b = (hit.match(/bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/) || []).slice(1).map(Number);
if (!b[0]) { console.log('NO_BOUNDS'); process.exit(1); }
const cx = Math.round((b[0] + b[2]) / 2), cy = Math.round((b[1] + b[3]) / 2);
console.log(`TAP ${cx},${cy} (bounds ${b.join(',')} )`);
adb(`input tap ${cx} ${cy}`);
await new Promise((r) => setTimeout(r, 3000));
adb('uiautomator dump /sdcard/q2.xml');
execSync(`adb -s ${serial} pull /sdcard/q2.xml "${tmp}"`);
const s2 = fs.readFileSync(tmp, 'utf8');
fs.writeFileSync(process.argv[4] || 'reports/_tap-after.xml', s2);
const rows = [];
for (const t of s2.matchAll(/<node[^>]*>/g)) {
  const a = (k) => (t[0].match(new RegExp(k + '="([^"]*)"')) || [])[1] || '';
  const txt = a('text'), desc = a('content-desc');
  if (txt || desc) rows.push((a('resource-id').split('/').pop() || '-') + ' | ' + (txt || desc));
}
console.log(rows.slice(0, 60).join('\n'));
console.log('TOTAL_TEXT_NODES', rows.length);
