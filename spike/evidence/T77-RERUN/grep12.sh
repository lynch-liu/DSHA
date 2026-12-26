#!/system/bin/sh
cd /data/data/com.dsh.shell/files/engine-4e4991f792f16bf6 || exit 1
grep -rln "api/session" node_modules/@deepseek-ai 2>/dev/null | head -8