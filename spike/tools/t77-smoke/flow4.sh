PORT=$(grep -o 'http://127.0.0.1:[0-9]*' files/dsh-home/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo "PORT=$PORT"
echo '== create =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"c1\",\"method\":\"session/create\",\"payload\":{\"args\":{\"request\":{\"cwd\":\"/data/local/tmp\"}}}}" "http://127.0.0.1:$PORT/api/session/create" | head -c 400
echo
SID=$(curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d '{"type":"client-request","rpcId":"c2","method":"session/list","payload":{"args":{"request":{"cwd":"/data/local/tmp"}}}}' "http://127.0.0.1:$PORT/api/session/list" | grep -o 'session-[0-9a-f-]*' | head -1)
echo "SID=$SID"
echo '== prompt =='
printf '{"type":"client-request","rpcId":"p1","method":"session/prompt","payload":{"args":{"request":{"requestId":"t77-req-9","sessionId":"'$SID'","mode":"queue","content":[{"type":"text","text":"call device_status"}]}}}' > files/tmp-body.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @files/tmp-body.json "http://127.0.0.1:$PORT/api/session/prompt" | head -c 300
echo
sleep 12
echo '== session files =='
ls files/dsh-home/sessions/--data-local-tmp--/$SID/
rm files/tmp-h.txt files/tmp-body.json