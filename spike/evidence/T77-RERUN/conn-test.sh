#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
PORT=41211
TOKEN=PDCYw7mSTAnP6DMCY-cvQDDZzjpTIGu-tvoBqBVafrY
echo "== raw connect headers =="
curl -s -m 4 -D - "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null | head -10
echo "== last log lines =="
tail -4 engine-stdout.log
echo "== now =="
date