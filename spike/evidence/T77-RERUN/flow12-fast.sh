#!/system/bin/sh
ENG=/data/user/0/com.dsh.shell/files
T=$ENG/tmp
mkdir -p $T
cd $ENG/dsh-home || exit 1
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
echo "PORT=$PORT TOKEN=$TOKEN"
curl -s -D $T/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" $T/h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo "cookie=$COOKIE"
SID="";
for i in 1 2 3 4 5; do
  printf "{\"type\":\"client-request\",\"rpcId\":\"cr1\",\"method\":\"session/create\",\"payload\":{\"args\":{\"request\":{\"cwd\":\"/data/local/tmp\",\"agentPreset\":\"standard\"}}}}\" > $T/body-create.json
  curl -s -m 5 -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @$T/body-create.json "http://127.0.0.1:$PORT/api/session/create" > $T/create.json
  SID=$(grep -o "session-[0-9a-f-]*" $T/create.json | head -1)
  echo "create try$i: $SID"
  [ -n "$SID" ] && break
  sleep 2
done
[ -z "$SID" ] && { echo CREATE_FAILED; head -c 400 $T/create.json; exit 1; }
printf "{\"type\":\"client-request\",\"rpcId\":\"cr2\",\"method\":\"session/selectModel\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\",\"provider\":\"deepseek-official\",\"model\":\"fake-deepseek\"}}}}\" > $T/body-model.json
curl -s -m 5 -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @$T/body-model.json "http://127.0.0.1:$PORT/api/session/selectModel" > $T/model.json
grep -o "selected" $T/model.json | head -1
printf "{\"type\":\"client-request\",\"rpcId\":\"cr3\",\"method\":\"session/prompt\",\"payload\":{\"args\":{\"request\":{\"requestId\":\"t77-req-13\",\"sessionId\":\"$SID\",\"mode\":\"queue\",\"content\":[{\"type\":\"text\",\"text\":\"call all 14 device tools one by one\"}]}}}}\" > $T/body-prompt.json
curl -s -m 5 -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @$T/body-prompt.json "http://127.0.0.1:$PORT/api/session/prompt" > $T/prompt.json
grep -o "accepted" $T/prompt.json | head -1
OUT=$T/t77fast.jsonl
echo "OUT=$OUT"
for i in $(seq 1 20); do
  printf "{\"type\":\"client-request\",\"rpcId\":\"ev$i\",\"method\":\"session/events\",\"payload\":{\"args\":{\"request\":{\"address\":{\"kind\":\"session\",\"sessionId\":\"$SID\"},\"maxMessages\":200}}}}\" > $T/ev.json
  R=$(curl -s -m 5 -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @$T/ev.json "http://127.0.0.1:$PORT/api/session/events")
  N=$(echo "$R" | grep -o "capability/invoke" | wc -l)
  echo "poll$i invokes=$N" >> $OUT
  if [ "$N" -ge 14 ]; then echo done >> $OUT; break; fi
  sleep 2
done
echo "== events tail =="
tail -8 $OUT