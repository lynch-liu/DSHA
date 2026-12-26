#!/system/bin/sh
cd /data/data/com.dsh.shell/files/dsh-home || exit 1
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h2.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h2.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
printf "{\"type\":\"client-request\",\"rpcId\":\"e9\",\"method\":\"session/events\",\"payload\":{\"args\":{\"request\":{\"address\":{\"kind\":\"session\",\"sessionId\":\"session-3c34db0a-024c-4497-b832-6dee6c3bc0d7\"}}}}" > tmp/ev2.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/ev2.json "http://127.0.0.1:$PORT/api/session/events" > tmp/ev2-out.json
wc -c tmp/ev2-out.json
head -c 1200 tmp/ev2-out.json