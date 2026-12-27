
const fs = require('fs');
const yaml = require('C:/LOCAL/DSHA/repo/android/build/payload-staging/node_modules/yaml/dist/index.js');
const src = fs.readFileSync('C:/LOCAL/DSHA/repo/spike/tools/t73-screenoff/device-patch-now.yml', 'utf8');
try {
  const doc = yaml.parse(src);
  console.log('parsed OK, entries=' + doc.length);
  for (const e of doc) {
    console.log((e.id || '(insert)') + ' :: ' + JSON.stringify(e.config || e.insert || {}).slice(0, 120));
  }
} catch (e) { console.log('YAML ERROR: ' + e.message); }
