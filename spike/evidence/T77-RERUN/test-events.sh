#!/system/bin/sh
cd /data/data/com.dsh.shell/files/dsh-home || exit 1
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h5.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h5.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
for i in 1 2 3; do
  printf "{\"type\":\"client-request\",\"rpcId\":\"evX$i\",\"method\":\"session/events\",\"payload\":{\"args\":{\"request\":{\"address\":{\"kind\":\"session\",\"sessionId\":\"session-3c34db0a-024c-4497-b832-6dee6c3bc0d7\"}}}}" > tmp/evx.json
  echo "try$i size=$(wc -c < tmp/evx.json):"
  curl -sv -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/evx.json "http://127.0.0.1:$PORT/api/session/events" 2>tmp/curl-err.txt | head -c 200
  echo
  grep -E "^< HTTP|^> " tmp/curl-err.txt | head -6
done