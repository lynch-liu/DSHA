PORT=$(grep -o 'http://127.0.0.1:[0-9]*' files/dsh-home/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
SID="session-64ee5548-22ce-4131-84a1-74d02ee0882e"
echo '== prompt =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"p1\",\"method\":\"session/prompt\",\"payload\":{\"args\":{\"request\":{\"requestId\":\"t77-req-3\",\"sessionId\":\"$SID\",\"mode\":\"prompt\",\"content\":[{\"type\":\"text\",\"text\":\"say hi\"}]}}}}" "http://127.0.0.1:$PORT/api/session/prompt" | head -c 600
echo
sleep 5
echo '== session.jsonl =='
ls files/dsh-home/sessions/--data-local-tmp--/session-64ee5548-22ce-4131-84a1-74d02ee0882e/
echo '== engine tail =='
tail -5 files/dsh-home/engine-stdout.log
rm files/tmp-h.txt