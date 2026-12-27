PORT=$(grep -o 'http://127.0.0.1:[0-9]*' files/dsh-home/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
printf '{"type":"client-request","rpcId":"e2","method":"session/events","payload":{"args":{"request":{"address":{"kind":"session","sessionId":"session-64ee5548-22ce-4131-84a1-74d02ee0882e"}}}}}' > files/tmp-body.json
echo "== events =="
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @files/tmp-body.json "http://127.0.0.1:$PORT/api/session/events" | head -c 2000
echo
rm files/tmp-h.txt files/tmp-body.json