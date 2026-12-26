cd /data/user/0/com.dsh.shell/files/dsh-home
PORT=$(grep -o 'http://127.0.0.1:[0-9]*' engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i '^set-cookie:' tmp/h.txt | sed 's/^[Ss]et-[Cc]ookie: //' | cut -d';' -f1)
printf '%s' '{"type":"client-request","rpcId":"e2","method":"session/events","payload":{"args":{"request":{"address":{"kind":"session","sessionId":"session-3e55eaff-fd81-4f95-925c-bdb448e13b10"}}}}}' > tmp/ev2.json
curl -s -X POST -H 'Content-Type: application/json' -H "Cookie: $COOKIE" --data-binary @tmp/ev2.json "http://127.0.0.1:$PORT/api/session/events" > tmp/ev-out2.json
wc -c tmp/ev-out2.json