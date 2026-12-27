TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
echo "token=$TOKEN"
curl -s -D files/tmp-h.txt "http://127.0.0.1:41445/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo "cookie=$COOKIE"
SID="session-f1d5cae9-947b-4136-8782-438e7da1d45a"
echo '== selectModel =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"sm1\",\"method\":\"session/selectModel\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\",\"provider\":\"deepseek\",\"model\":\"fake-deepseek\"}}}}" http://127.0.0.1:41445/api/session/selectModel

echo ''; echo '== state after =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"st1\",\"method\":\"session/state\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\"}}}}" http://127.0.0.1:41445/api/session/state | head -c 1200