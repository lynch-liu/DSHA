#!/usr/bin/env node
process.on('uncaughtException', (e) => { console.error('UNCAUGHT:', e && e.stack || e); process.exit(9); });
process.on('unhandledRejection', (e) => { console.error('UNHANDLED:', e && e.stack || e); process.exit(8); });
try {
  const { runCli } = await import('/data/data/com.dsh.shell/files/engine-f53f57659169b139/node_modules/@deepseek-ai/dsh/lib/bin.js');
  await runCli();
  console.error('RUNCLI RESOLVED');
} catch (e) {
  console.error('CAUGHT:', e && e.stack || e);
  process.exit(7);
}