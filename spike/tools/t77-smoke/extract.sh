cd /data/user/0/com.dsh.shell/files/dsh-home
PORT=$(grep -o 'http://127.0.0.1:[0-9]*' engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
SID=$(ls -t sessions/--data-local-tmp--/ | head -1)
echo "SID=$SID"
printf '{"type":"client-request","rpcId":"e1","method":"session/events","payload":{"args":{"request":{"address":{"kind":"session","sessionId":"'$SID'"}}}}}' > tmp/ev.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/ev.json "http://127.0.0.1:$PORT/api/session/events" > tmp/ev-out.json
node -e 'const d=require("/data/user/0/com.dsh.shell/files/dsh-home/tmp/ev-out.json"); const evs=(d.result.value&&d.result.value.events)||d.result.value&&d.result.value.events||[]; ' 2>/dev/null || true
grep -o '"name":"[a-z_]*"' tmp/ev-out.json | sort | uniq -c
echo '--- tool results ---'
grep -o '"toolName":"[a-z_]*"' tmp/ev-out.json | sort -u
echo '--- notification listener check ---'
rm tmp/h.txt tmp/ev.json tmp/ev-out.json