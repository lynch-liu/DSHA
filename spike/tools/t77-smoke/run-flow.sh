sleep 8
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
echo "token=$TOKEN"
curl -s -D files/tmp-h.txt "http://127.0.0.1:41445/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo "cookie=$COOKIE" | head -c 80; echo
SID=$(curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"c1\",\"method\":\"session/create\",\"payload\":{\"args\":{\"request\":{\"cwd\":\"/data/local/tmp\"}}}}" http://127.0.0.1:41445/api/session/create | sed -E "s/.*\"sessionId\":\"([^\"]+)\".*/\1/" | head -1)
echo "sid=$SID"
echo '== selectModel =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"sm1\",\"method\":\"session/selectModel\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\",\"provider\":\"deepseek-official\",\"model\":\"fake-deepseek\"}}}}" http://127.0.0.1:41445/api/session/selectModel

echo '== prompt =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"p1\",\"method\":\"session/prompt\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\",\"mode\":\"queue\",\"content\":[{\"type\":\"text\",\"text\":\"Please invoke each of your device tools once, in descriptor order, and report the results.\"}]}}}}" http://127.0.0.1:41445/api/session/prompt | head -c 300

echo ''; echo '== state 10s later =='
sleep 10
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"st1\",\"method\":\"session/state\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\"}}}}" http://127.0.0.1:41445/api/session/state | head -c 700