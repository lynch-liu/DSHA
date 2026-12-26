#!/system/bin/sh
cd /data/data/com.dsh.shell/files/engine-4e4991f792f16bf6 || exit 1
grep -rl "session/events" node_modules/@deepseek-ai 2>/dev/null | head -8