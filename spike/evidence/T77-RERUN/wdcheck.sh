#!/system/bin/sh
echo "== engine dir now =="
run-as com.dsh.shell cat /data/user/0/com.dsh.shell/files/engine-current 2>/dev/null
echo "== stdout tail (run-as) =="
run-as com.dsh.shell sh -c "tail -6 /data/user/0/com.dsh.shell/files/engine-stdout.log"
echo "== watchdog/restart lines =="
logcat -d -t 600 | grep -iE "engineDied|watchdog|probe|did not activate" | tail -6
echo "== EngineService last 5 =="
logcat -d -t 600 | grep "EngineService" | tail -5
echo "== process alive =="
ps -A | grep com.dsh.shell | head -3