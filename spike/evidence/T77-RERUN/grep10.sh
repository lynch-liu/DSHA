#!/system/bin/sh
cd /data/data/com.dsh.shell/files/engine-4e4991f792f16bf6 || exit 1
grep -rln "session/state" node_modules/@deepseek-ai/dsh-api-session-controller/lib 2>/dev/null | head -3
grep -n "session/state" node_modules/@deepseek-ai/dsh-api-session-controller/lib/typert.host.js | head -3