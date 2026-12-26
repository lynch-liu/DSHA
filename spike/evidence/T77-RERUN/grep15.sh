#!/system/bin/sh
cd /data/data/com.dsh.shell/files/engine-4e4991f792f16bf6 || exit 1
find . -name "flock*" 2>/dev/null | head -10
echo ===
ls node_modules/@deepseek-ai 2>/dev/null | head -30