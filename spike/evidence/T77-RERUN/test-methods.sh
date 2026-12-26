#!/system/bin/sh
cd /data/data/com.dsh.shell/files/dsh-home || exit 1
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h6.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h6.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
for M in session/list host/info session/events; do
  printf "{\"type\":\"client-request\",\"rpcId\":\"t1\",\"method\":\"$M\",\"payload\":{\"args\":{\"request\":{\"address\":{\"kind\":\"session\",\"sessionId\":\"session-3c34db0a-024c-4497-b832-6dee6c3bc0d7\"}}}}}" > tmp/m.json
  echo "== $M =="
  curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/m.json "http://127.0.0.1:$PORT/api/$M" | head -c 220
  echo
done