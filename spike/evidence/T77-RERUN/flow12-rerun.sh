#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo "PORT=$PORT TOKEN_SET=${TOKEN:+yes}"
echo "== create =="
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @/data/local/tmp/body-create.json "http://127.0.0.1:$PORT/api/session/create" > tmp/create.json
head -c 300 tmp/create.json
echo
SID=$(grep -o "session-[0-9a-f-]*" tmp/create.json | head -1)
echo "SID=$SID"
echo "== selectModel =="
printf '{"type":"client-request","rpcId":"sm","method":"session/selectModel","payload":{"args":{"request":{"sessionId":"'$SID'","provider":"deepseek-official","model":"fake-deepseek"}}}}' > tmp/sm.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/sm.json "http://127.0.0.1:$PORT/api/session/selectModel" | head -c 200
echo
echo "== prompt =="
printf '{"type":"client-request","rpcId":"p1","method":"session/prompt","payload":{"args":{"request":{"requestId":"t77-req-13","sessionId":"'$SID'","mode":"queue","content":[{"type":"text","text":"call all 14 device tools one by one"}]}}}}' > tmp/body.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/body.json "http://127.0.0.1:$PORT/api/session/prompt" | head -c 150
echo
sleep 120
echo "== events =="
printf '{"type":"client-request","rpcId":"e1","method":"session/events","payload":{"args":{"request":{"address":{"kind":"session","sessionId":"'$SID'"}}}}}' > tmp/ev.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/ev.json "http://127.0.0.1:$PORT/api/session/events" > tmp/ev-out.json
wc -c tmp/ev-out.json
tail -c 3000 tmp/ev-out.json