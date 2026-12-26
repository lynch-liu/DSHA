#!/system/bin/sh
cd /data/data/com.dsh.shell/files/dsh-home || exit 1
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h4.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h4.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo "PORT=$PORT"
printf "{\"type\":\"client-request\",\"rpcId\":\"st1\",\"method\":\"session/state\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"session-f1d5cae9-947b-4136-8782-438e7da1d45a\"}}}}" > tmp/st.json
echo "--- session/state ---"
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/st.json "http://127.0.0.1:$PORT/api/session/state" | head -c 300
echo
printf "{\"type\":\"client-request\",\"rpcId\":\"ev2\",\"method\":\"session/events\",\"payload\":{\"args\":{\"request\":{\"address\":{\"kind\":\"session\",\"sessionId\":\"session-f1d5cae9-947b-4136-8782-438e7da1d45a\"}}}}" > tmp/ev4.json
echo "--- session/events raw body hex ---"
od -c tmp/ev4.json | head -5
echo "--- session/events ---"
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/ev4.json "http://127.0.0.1:$PORT/api/session/events" | head -c 300
echo