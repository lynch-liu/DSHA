#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home
PORT=$(grep -o 'http://127.0.0.1:[0-9]*' engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' engine-stdout.log | tail -1 | cut -d= -f2)
echo "PORT=$PORT TOKEN=$TOKEN"
curl -s -D /data/local/tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
head -20 /data/local/tmp/h.txt
echo ===CREATE===
curl -s -X POST -H "Content-Type: application/json" --data-binary @/data/local/tmp/body-create.json "http://127.0.0.1:$PORT/api/session/create" | head -c 400
echo
