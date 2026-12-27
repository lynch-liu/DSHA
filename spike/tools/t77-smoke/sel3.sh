cd /data/user/0/com.dsh.shell/files/dsh-home
PORT=$(grep -o 'http://127.0.0.1:[0-9]*' engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
printf '{"type":"client-request","rpcId":"s1","method":"modelSelection/select","payload":{"args":{"request":{"provider":"deepseek-official","model":"fake-deepseek"}}}}' > tmp/b.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/b.json "http://127.0.0.1:$PORT/api/modelSelection/select" | head -c 300
echo
rm tmp/h.txt tmp/b.json