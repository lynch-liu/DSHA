'use strict';

// Upstream DSH uses Node 24's built-in node:sqlite (DatabaseSync), not an
// external N-API SQLite package. This probe asks whether that built-in is
// compiled into the baseline libnode.so and can actually execute SQL.
try {
  const sqlite = require('node:sqlite');
  const db = new sqlite.DatabaseSync(':memory:');
  const sqliteVersion = db.prepare('SELECT sqlite_version() AS version').get().version;
  db.exec('CREATE TABLE probe (id INTEGER PRIMARY KEY, value TEXT NOT NULL)');
  const inserted = db.prepare('INSERT INTO probe (value) VALUES (?)').run('android-arm64');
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
