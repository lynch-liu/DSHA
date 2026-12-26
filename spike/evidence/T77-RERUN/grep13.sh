#!/system/bin/sh
cd /data/data/com.dsh.shell/files || exit 1
echo "== engine-4e4991f792f16bf6 flock.js =="
cat engine-4e4991f792f16bf6/node_modules/@deepseek-ai/dsh-node-addon-system/lib/flock.js 2>/dev/null | head -20
echo "== top-level dsh-home flock.js =="
cat dsh-home/node_modules/@deepseek-ai/dsh-node-addon-system/lib/flock.js 2>/dev/null | head -5
echo "== engine-current =="
readlink engine-current