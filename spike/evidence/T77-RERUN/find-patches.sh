#!/system/bin/sh
echo "cwd=$(pwd)"
ls -d /data/local/tmp/t77patches 2>&1
ls -d /data/data/com.dsh.shell/files/tmp/t77patches 2>&1
find /data/data/com.dsh.shell/files -maxdepth 3 -name "t77patches" 2>/dev/null
find /data/local/tmp -maxdepth 1 -name "t77patches" 2>/dev/null