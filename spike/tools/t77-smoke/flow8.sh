cd /data/user/0/com.dsh.shell/files/dsh-home
pwd
PORT=$(grep -o 'http://127.0.0.1:[0-9]*' engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo "PORT=$PORT COOKIE=${COOKIE:0:30}..."
echo '== create =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @/data/local/tmp/body-create.json "http://127.0.0.1:$PORT/api/session/create" > files/tmp-create.json
head -c 300 files/tmp-create.json
echo
SID=$(grep -o "session-[0-9a-f-]*" files/tmp-create.json | head -1)
echo "SID=$SID"
echo '== prompt =='
printf '{"type":"client-request","rpcId":"p1","method":"session/prompt","payload":{"args":{"request":{"requestId":"t77-req-10","sessionId":"'$SID'","mode":"queue","content":[{"type":"text","text":"call device_status"}]}}}}' > files/tmp-body.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @files/tmp-body.json "http://127.0.0.1:$PORT/api/session/prompt" | head -c 200
echo
sleep 20
echo '== session dir =='
ls sessions/--data-local-tmp--/$SID/
echo '== events tail =='
printf '{"type":"client-request","rpcId":"e1","method":"session/events","payload":{"args":{"request":{"address":{"kind":"session","sessionId":"'$SID'"}}}}}' > files/tmp-ev.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @files/tmp-ev.json "http://127.0.0.1:$PORT/api/session/events" > files/tmp-ev-out.json
tail -c 1300 files/tmp-ev-out.json
echo
rm files/tmp-h.txt files/tmp-body.json files/tmp-ev.json files/tmp-create.json files/tmp-ev-out.json