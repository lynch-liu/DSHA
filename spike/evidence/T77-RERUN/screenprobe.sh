#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" tmp/h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
printf '{"type":"client-request","rpcId":"sr","method":"tool/invoke","payload":{"args":{"request":{"toolName":"screen_read","arguments":{}}}}}' > tmp/sr.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/sr.json "http://127.0.0.1:$PORT/api/tool/invoke"
echo
printf '{"type":"client-request","rpcId":"st","method":"tool/invoke","payload":{"args":{"request":{"toolName":"screen_tap","arguments":{"x":540,"y":960}}}}}' > tmp/st.json
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @tmp/st.json "http://127.0.0.1:$PORT/api/tool/invoke"
echo