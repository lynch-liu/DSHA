PORT=$(grep -o 'http://127.0.0.1:[0-9]*' files/dsh-home/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
SID="session-f857041e-45f4-44f6-8119-5419f5339b89"
echo '== events =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"e1\",\"method\":\"session/events\",\"payload\":{\"args\":{\"request\":{\"address\":{\"kind\":\"session\",\"sessionId\":\"$SID\"}}}}" "http://127.0.0.1:$PORT/api/session/events" | head -c 2500