#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
echo "PORT=$PORT TOKEN=$TOKEN"
curl -s -m 3 "http://127.0.0.1:$PORT/ping?token=$TOKEN" | head -c 200
echo
tail -3 engine-stdout.log