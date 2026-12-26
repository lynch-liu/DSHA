#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== total lines =="
wc -l engine-stdout.log
echo "== last 40 lines =="
tail -40 engine-stdout.log