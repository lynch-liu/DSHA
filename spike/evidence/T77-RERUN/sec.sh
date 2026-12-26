#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
sed -n "2600,2630p" engine-stdout.log