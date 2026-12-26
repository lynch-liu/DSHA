#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== last dsh web =="
grep "dsh web" engine-stdout.log | tail -2
echo "== ARGV count =="
grep -c ARGV engine-stdout.log
echo "== last 6 lines =="
tail -6 engine-stdout.log
echo "== logcat engine =="
logcat -d -t 120 | grep -iE "EngineService|watchdog|SIGABRT|dsh.*crash" | tail -10