#!/system/bin/sh
cd /data/data/com.dsh.shell/files/dsh-home || exit 1
mkdir -p tmp
OUT=tmp/t77-rerun.log
: > $OUT
say() { echo "$1" >> $OUT; }
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
say "PORT=$PORT TOKEN=$TOKEN"
curl -s -D tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
say COOKIE=$COOKIE
echo "== create ==" >> $OUT
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @/data/local/tmp/body-create.json "http://127.0.0.1:$PORT/api/session/create" > tmp/create.json
head -c 300 tmp/create.json >> $OUT; echo >> $OUT
SID=$(grep -o "session-[0-9a-f-]*" tmp/create.json | head -1)
say SID=$SID
echo "== selectModel ==" >> $OUT
printf "{\"type\":\"client-request\",\"rpcId\":\"sm\",\"method\":\"session/selectModel\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\",\"provider\":\"deepseek-official\",\"model\":\"fake-deepseek\"}}}}" > tmp/sm.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/sm.json "http://127.0.0.1:$PORT/api/session/selectModel" >> $OUT; echo >> $OUT
echo "== prompt ==" >> $OUT
printf "{\"type\":\"client-request\",\"rpcId\":\"p1\",\"method\":\"session/prompt\",\"payload\":{\"args\":{\"request\":{\"requestId\":\"t77-req-13\",\"sessionId\":\"$SID\",\"mode\":\"queue\",\"content\":[{\"type\":\"text\",\"text\":\"call all 14 device tools one by one\"}]}}}}" > tmp/body.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/body.json "http://127.0.0.1:$PORT/api/session/prompt" >> $OUT; echo >> $OUT
echo "== events poll ==" >> $OUT
for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
  P2=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
  printf "{\"type\":\"client-request\",\"rpcId\":\"e$i\",\"method\":\"session/events\",\"payload\":{\"args\":{\"request\":{\"address\":{\"kind\":\"session\",\"sessionId\":\"$SID\"}}}}" > tmp/ev.json
  R=$(curl -s --max-time 3 -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/ev.json "http://127.0.0.1:$P2/api/session/events")
  N=$(echo "$R" | grep -o "capability/invoke" | wc -l)
  say "poll$i port=$P2 invokes=$N"
  if [ "$N" -ge 14 ]; then say "ALL14 REACHED"; echo "$R" > tmp/ev-out.json; break; fi
  sleep 2
done
echo "== final ==" >> $OUT
tail -c 3000 tmp/ev-out.json >> $OUT 2>/dev/null