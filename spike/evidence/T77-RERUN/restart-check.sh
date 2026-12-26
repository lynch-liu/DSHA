#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== last-failure =="
cat engine-last-failure.txt
echo "== dsh web lines (last 6) =="
grep -n "dsh web:" engine-stdout.log | tail -6
echo "== restart/watchdog lines (last 6) =="
grep -nE "restart|watchdog|engine died|probe" engine-stdout.log | tail -6
echo "== ARGV count =="
grep -c ARGV engine-stdout.log