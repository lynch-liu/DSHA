#!/system/bin/sh
echo "== EngineService last 15 =="
logcat -d -t 800 | grep "EngineService" | tail -15
echo "== crash last 10 =="
logcat -b crash -d -t 60 | tail -10
echo "== node/uncaught last 10 =="
logcat -d -t 800 | grep -iE "uncaught|Fatal|dsh" | tail -10