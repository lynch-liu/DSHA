#!/system/bin/sh
ENG=/data/user/0/com.dsh.shell/files
T=$ENG/tmp
mkdir -p $T
cd $ENG/dsh-home || exit 1
PORT=
BEFORE=$(grep -c "dsh web" /data/user/0/com.dsh.shell/files/dsh-home/engine-stdout.log)
for i in $(seq 1 30); do
  PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
  NOW=$(grep -c "dsh web" /data/user/0/com.dsh.shell/files/dsh-home/engine-stdout.log)
  PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
  if [ "$NOW" -gt "$BEFORE" ] && [ -n "$PORT" ]; then break; fi
  sleep 1
done
echo "PORT=$PORT"
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D $T/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" $T/h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
printf "{\"type\":\"client-request\",\"rpcId\":\"cr1\",\"method\":\"session/create\",\"payload\":{\"args\":{\"request\":{\"cwd\":\"/data/local/tmp\",\"agentPreset\":\"standard\"}}}}" > $T/body-create.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @$T/body-create.json "http://127.0.0.1:$PORT/api/session/create" > $T/create.json
SID=$(grep -o "session-[0-9a-f-]*" $T/create.json | head -1)
echo "create: $SID"
printf "{\"type\":\"client-request\",\"rpcId\":\"cr2\",\"method\":\"session/selectModel\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\",\"provider\":\"deepseek-official\",\"model\":\"fake-deepseek\"}}}}" > $T/body-model.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @$T/body-model.json "http://127.0.0.1:$PORT/api/session/selectModel" > $T/model.json
grep -o "selected" $T/model.json | head -1
printf "{\"type\":\"client-request\",\"rpcId\":\"cr3\",\"method\":\"session/prompt\",\"payload\":{\"args\":{\"request\":{\"requestId\":\"t77-req-13\",\"sessionId\":\"$SID\",\"mode\":\"queue\",\"content\":[{\"type\":\"text\",\"text\":\"call all 14 device tools one by one\"}]}}}}" > $T/body-prompt.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @$T/body-prompt.json "http://127.0.0.1:$PORT/api/session/prompt" > $T/prompt.json
grep -o "accepted" $T/prompt.json | head -1
sleep 8
printf "{\"type\":\"client-request\",\"rpcId\":\"ev9\",\"method\":\"session/events\",\"payload\":{\"args\":{\"request\":{\"address\":{\"kind\":\"session\",\"sessionId\":\"$SID\"},\"maxMessages\":200}}}}" > $T/ev.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @$T/ev.json "http://127.0.0.1:$PORT/api/session/events" > $T/events.json
echo "invokes=$(grep -o "capability/invoke" $T/events.json | wc -l)"
echo "turn_end=$(grep -o "turn/end" $T/events.json | wc -l)"
echo FINAL_DONE