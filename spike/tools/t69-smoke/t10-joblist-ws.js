// t10: drive job/list through the Gateway WS stream carrier (/api/remote.mux).
import { readFileSync } from 'node:fs';
const entryPath = process.argv[2];
const sessionId = process.argv[3];
const baseUrl = process.argv[4] || 'http://127.0.0.1:18999';
const wsUrl = baseUrl.replace(/^http/, 'ws') + '/api/remote.mux';
const entry = readFileSync(entryPath, 'utf8');
const m = entry.match(/^set-cookie:\s*([^;]+)/mi);
if (!m) { console.error('NO COOKIE in entry file'); process.exit(1); }
const cookie = m[1].trim();
console.log('cookie head:', cookie.slice(0, 40) + '...');
const streamId = 't10-joblist-' + Date.now();
const openFrame = JSON.stringify({ type: 'open', streamId, endpoint: 'job/list', payload: { args: { request: { sessionId } } } });
const ws = new WebSocket(wsUrl, { headers: { Cookie: cookie } });
const frames = [];
let done = false;
ws.addEventListener('open', () => { console.log('WS open -> send open frame for job/list'); ws.send(openFrame); });
ws.addEventListener('message', (ev) => {
  const text = typeof ev.data === 'string' ? ev.data : String(ev.data);
  frames.push(text);
  console.log('FRAME:', text.slice(0, 800));
  const v = JSON.parse(text);
  if (v.type === 'end' || v.type === 'error') { done = true; setTimeout(() => { ws.close(); process.exit(0); }, 500); }
});
ws.addEventListener('error', (e) => { console.error('WS error:', e.message || e); process.exit(1); });
ws.addEventListener('close', () => { console.log('WS closed'); process.exit(0); });
setTimeout(() => {
  if (!done) {
    console.log('timeout: ' + frames.length + ' frames received');
    try { ws.send(JSON.stringify({ type: 'end', streamId })); } catch {}
    setTimeout(() => process.exit(0), 500);
  }
}, 8000);
