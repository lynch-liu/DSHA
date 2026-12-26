#!/system/bin/sh
echo "== lmk/ActivityManager kills =="
logcat -d -t 3000 | grep -iE "lowmemorykiller|lmkd|Killing|Killed|ActivityManager.*com.dsh.shell" | tail -15
echo "== EngineService all (last 20) =="
logcat -d -t 3000 | grep "EngineService" | tail -20
echo "== current engine dir =="
cat /data/user/0/com.dsh.shell/files/engine-current 2>/dev/null