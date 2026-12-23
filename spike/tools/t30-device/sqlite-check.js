'use strict';
// t30-device node:sqlite availability (production payload runs on real arm64).
try {
  const sqlite = require('node:sqlite');
  const db = new sqlite.DatabaseSync(':memory:');
  const sqliteVersion = db.prepare('SELECT sqlite_version() AS version').get().version;
  db.exec('CREATE TABLE probe (id INTEGER PRIMARY KEY, value TEXT NOT NULL)');
  const inserted = db.prepare('INSERT INTO probe (value) VALUES (?)').run('android-arm64-real');
  const row = db.prepare('SELECT id, value FROM probe').get();
  db.close();
  console.log('SQLITE_BUILTIN_OK ' + JSON.stringify({
    module: 'node:sqlite',
    exports: Object.keys(sqlite).sort(),
    sqliteVersion,
    insertedChanges: Number(inserted.changes),
    row: { id: Number(row.id), value: row.value },
    arch: process.arch,
    platform: process.platform,
  }));
} catch (err) {
  console.error('SQLITE_BUILTIN_FAILED ' + JSON.stringify({
    name: err && err.name,
    code: err && err.code,
    message: err && err.message,
  }));
  process.exitCode = 1;
}
