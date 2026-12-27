PORT=$(grep -o 'http://127.0.0.1:[0-9]*' files/dsh-home/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
SID="session-f857041e-45f4-44f6-8119-5419f5339b89"
echo '== prompt again =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"p3\",\"method\":\"session/prompt\",\"payload\":{\"args\":{\"request\":{\"requestId\":\"t77-req-2\",\"sessionId\":\"$SID\",\"mode\":\"queue\",\"content\":[{\"type\":\"text\",\"text\":\"Say hello and list your available tools.\"}]}}}}" "http://127.0.0.1:$PORT/api/session/prompt"

echo ''; echo '== state 25s later =='
sleep 25
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"st3\",\"method\":\"session/state\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\"}}}}" "http://127.0.0.1:$PORT/api/session/state" | head -c 900