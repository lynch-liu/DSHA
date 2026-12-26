#!/system/bin/sh
# FR-CAP-4 on-device verification (API35 emulator / API37 device).
# Boots the engine, drives one app_launch through the fake-llm cycle, dumps the tool result.
set -e
HOME=/data/user/0/com.dsh.shell/files/dsh-home
PORT=$(grep -o 'http://127.0.0.1:[0-9]*' $HOME/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' $HOME/engine-stdout.log | tail -1 | cut -d= -f2)
echo port=$PORT token=$TOKEN
curl -s -D /data/local/tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i '^set-cookie:' /data/local/tmp/h.txt | sed 's/^[Ss]et-[Cc]ookie: //' | cut -d';' -f1)
SID=$(curl -s -X POST -H 'Content-Type: application/json' -H "Cookie: $COOKIE" -d '{"type":"client-request","rpcId":"c1","method":"session/create","payload":{"args":{"request":{"cwd":"/data/local/tmp"}}}}' "http://127.0.0.1:$PORT/api/session/create" | sed -E 's/.*"sessionId":"([^"]+)".*/\1/' | head -1)
echo sid=$SID
curl -s -X POST -H 'Content-Type: application/json' -H "Cookie: $COOKIE" -d '{"type":"client-request","rpcId":"sm1","method":"session/selectModel","payload":{"args":{"request":{"sessionId":"'$SID'","provider":"deepseek-official","model":"fake-deepseek"}}}}' "http://127.0.0.1:$PORT/api/session/selectModel" | head -c 200
echo
curl -s -X POST -H 'Content-Type: application/json' -H "Cookie: $COOKIE" -d '{"type":"client-request","rpcId":"p1","method":"session/prompt","payload":{"args":{"request":{"sessionId":"'$SID'","mode":"queue","content":[{"type":"text","text":"Please invoke each of your device tools once, in descriptor order, and report the results."}]}}}}' "http://127.0.0.1:$PORT/api/session/prompt" | head -c 200
echo
sleep 75
curl -s -X POST -H 'Content-Type: application/json' -H "Cookie: $COOKIE" -d '{"type":"client-request","rpcId":"ev1","method":"session/events","payload":{"args":{"request":{"address":{"kind":"session","sessionId":"'$SID'"}}}}}' "http://127.0.0.1:$PORT/api/session/events" > /data/local/tmp/ev-out.json
echo '--- app_launch tool result ---'
grep -o '"name":"app_launch"[^
]{0,400}' /data/local/tmp/ev-out.json | head -2 || true
echo '--- lastDisplayError occurrences ---'
grep -c 'lastDisplayError' /data/local/tmp/ev-out.json || true
echo '--- background screen note occurrences ---'
grep -c 'background screen' /data/local/tmp/ev-out.json || true
echo DONE
