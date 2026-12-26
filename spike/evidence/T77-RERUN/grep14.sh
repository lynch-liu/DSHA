#!/system/bin/sh
cd /data/data/com.dsh.shell/files || exit 1
echo "== engine-4e4991f792f16bf6 flock.js =="
head -25 engine-4e4991f792f16bf6/node_modules/@deepseek-ai/dsh-node-addon-system/lib/flock.js 2>/dev/null
echo "== ls node_modules/@deepseek-ai/dsh-node-addon-system/lib =="
ls engine-4e4991f792f16bf6/node_modules/@deepseek-ai/dsh-node-addon-system/lib 2>/dev/null | head