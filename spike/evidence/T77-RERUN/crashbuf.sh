#!/system/bin/sh
echo "== crash buffer =="
logcat -b crash -d -t 100 | tail -30
echo "== main buffer around 09:18:11 =="
logcat -b main -d -t 4000 | grep -E "09:18:0|09:18:1|09:18:2" | grep -iE "dsh|engine|signal|kill|die|abort" | head -20