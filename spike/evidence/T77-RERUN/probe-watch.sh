#!/system/bin/sh
logcat -d -t 300 | grep "EngineService" | tail -10
cd /data/user/0/com.dsh.shell/files/dsh-home
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
echo "current PORT=$PORT"
printf "GET / HTTP/1.0\r\nHost: 127.0.0.1\r\n\r\n" | timeout 3 nc 127.0.0.1 $PORT | head -1