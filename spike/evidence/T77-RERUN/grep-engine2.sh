#!/system/bin/sh
cd /data/data/com.dsh.shell/files/dsh-home || exit 1
wc -l engine-stdout.log
tail -60 engine-stdout.log