PORT=$(grep -o 'http://127.0.0.1:[0-9]*' files/dsh-home/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo "PORT=$PORT"
echo '== session/create =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"c1\",\"method\":\"session/create\",\"payload\":{\"args\":{\"request\":{\"cwd\":\"/data/local/tmp\"}}}}" "http://127.0.0.1:$PORT/api/session/create" | head -c 1500
echo
echo '== sessions dir =='
ls files/dsh-home/sessions/--data-local-tmp--/ | tail -5
find files/dsh-home/sessions/--data-local-tmp--/ -name '*.jsonl' | head -5
rm files/tmp-h.txt