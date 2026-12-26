#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== last dsh web lines =="
grep "dsh web" engine-stdout.log | tail -3
echo "== last ARGV =="
grep ARGV engine-stdout.log | tail -2
echo "== logcat dsh/engine =="
logcat -d -t 200 | grep -iE "dsh|engine|watchdog" | tail -12