#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
echo "PORT=$PORT"
printf "GET / HTTP/1.0
Host: 127.0.0.1

" | timeout 5 nc 127.0.0.1 $PORT | head -3
echo "nc-exit=$?"
echo "== EngineService lines (last 10) =="
logcat -d -t 150 | grep "EngineService" | tail -10