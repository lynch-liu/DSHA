#!/system/bin/sh
echo "== engine dir =="
cat /data/user/0/com.dsh.shell/files/engine-current 2>/dev/null
echo "== stdout tail =="
tail -8 /data/user/0/com.dsh.shell/files/engine-stdout.log
echo "== yaml errors? =="
logcat -d -t 300 | grep -iE "YAMLParse|failed to parse overlay" | tail -3
echo "== EngineService =="
logcat -d -t 300 | grep "EngineService" | tail -5