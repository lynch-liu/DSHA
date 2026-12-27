// t77 fake Anthropic Messages server: cycles the 14 device tools as tool_use
// blocks, one per turn, then returns a final text message. Logs every request.
// Usage: node fake-llm.js [port] [logFile]
import http from 'node:http';
import fs from 'node:fs';

const PORT = Number(process.argv[2] || 8787);
const LOG = process.argv[3] || 'C:\\LOCAL\\DSHA\\repo\\spike\\tools\\t77-smoke\\fake-llm.log';

// The 14 device tools, in descriptor order (CapabilityHub descriptors).
const TOOLS = [
  'file_read', 'file_list', 'file_write', 'screen_read', 'screen_tap',
  'device_status', 'setting_get', 'notification_list', 'notification_dismiss',
  'notification_reply', 'app_list', 'app_launch', 'contacts_search', 'clipboard_get',
];

// Args handed to each tool (valid per its schema).
const ARGS = {
  file_read: { path: 'README.md' },
  file_list: { dir: '.', recursive: false },
  file_write: { path: 't77-probe.txt', content: 't77 capability invoke probe' },
  screen_read: {},
  screen_tap: { x: 540, y: 960 },
  device_status: {},
  setting_get: { key: 'airplane_mode' },
  notification_list: { filter: 'all' },
  notification_dismiss: { key: 'dummy' },
  notification_reply: { key: 'dummy', text: 'ok' },
  app_list: {},
  app_launch: { package: 'com.android.settings' },
  contacts_search: { query: 't77' },
  clipboard_get: {},
};

const server = http.createServer((req, res) => {
  let body = '';
  req.on('data', (c) => { body += c; });
  req.on('end', () => {
    const line = `${new Date().toISOString()} ${req.method} ${req.url} x-api-key=${req.headers['x-api-key']?.slice(0, 12)}… body=${body.length}B`;
    fs.appendFileSync(LOG, line + '\n');
    if (req.method === 'POST' && (req.url === '/messages' || req.url === '/v1/messages')) {
      let parsed = {};
      try { parsed = JSON.parse(body); } catch {}
      // Count how many tool_result blocks the conversation already contains.
      const history = parsed.messages || [];
      let toolTurns = 0;
      for (const m of history) {
        for (const c of (m.content || [])) if (c.type === 'tool_result') toolTurns++;
      }
      fs.appendFileSync(LOG, `  turn=${toolTurns}/${TOOLS.length}\n`);
      res.writeHead(200, { 'content-type': 'text/event-stream' });
      const send = (event, data) => { res.write(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`); };
      if (toolTurns < TOOLS.length) {
        const tool = TOOLS[toolTurns];
        fs.appendFileSync(LOG, `  -> tool_use ${tool} ${JSON.stringify(ARGS[tool])}\n`);
        send('message_start', { type: 'message_start', message: { id: `msg_fake_${toolTurns}`, type: 'message', role: 'assistant', model: 'fake-deepseek', content: [], usage: { input_tokens: 1, output_tokens: 0 } } });
        send('content_block_start', { type: 'content_block_start', index: 0, content_block: { type: 'tool_use', id: `toolu_fake_${toolTurns}`, name: tool, input: {} } });
        send('content_block_delta', { type: 'content_block_delta', index: 0, delta: { type: 'input_json_delta', partial_json: JSON.stringify(ARGS[tool]) } });
        send('content_block_stop', { type: 'content_block_stop', index: 0 });
        send('message_delta', { type: 'message_delta', delta: { stop_reason: 'tool_use', stop_sequence: null }, usage: { output_tokens: 1 } });
        send('message_stop', { type: 'message_stop' });
        res.end();
        return;
      }
      fs.appendFileSync(LOG, '  -> final text\n');
      send('message_start', { type: 'message_start', message: { id: 'msg_fake_final', type: 'message', role: 'assistant', model: 'fake-deepseek', content: [], usage: { input_tokens: 1, output_tokens: 0 } } });
      send('content_block_start', { type: 'content_block_start', index: 0, content_block: { type: 'text', text: '' } });
      send('content_block_delta', { type: 'content_block_delta', index: 0, delta: { type: 'text_delta', text: 't77: all 14 device tools invoked on real device.' } });
      send('content_block_stop', { type: 'content_block_stop', index: 0 });
      send('message_delta', { type: 'message_delta', delta: { stop_reason: 'end_turn', stop_sequence: null }, usage: { output_tokens: 1 } });
      send('message_stop', { type: 'message_stop' });
      res.end();
      return;
    }
    if (req.method === 'POST' && req.url === '/models') {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify({ data: [{ id: 'fake-deepseek', type: 'model', owned_by: 'fake' }], first_id: 'fake-deepseek', last_id: 'fake-deepseek' }));
      return;
    }
    fs.appendFileSync(LOG, '  -> 404\n');
    res.writeHead(404); res.end('not found');
  });
});
server.listen(PORT, '0.0.0.0', () => {
  fs.writeFileSync(LOG, `t77 fake-llm listening on ${PORT}\n`);
  console.log(`t77 fake-llm listening on ${PORT}`);
});
