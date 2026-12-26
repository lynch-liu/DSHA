#!/system/bin/sh
cd /data/data/com.dsh.shell/files/engine-4e4991f792f16bf6 || exit 1
grep -rl "body is not JSON" . 2>/dev/null | head -5