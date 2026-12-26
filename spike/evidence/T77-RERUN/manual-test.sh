#!/system/bin/sh
PORT=42729
TOKEN=vV9eLpOpG7gyMXngE80ysJbmGuLMXCDsGhXyhGrcA_c
curl -s -m 5 -D /data/local/tmp/h2.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
grep -i set-cookie /data/local/tmp/h2.txt | head -2
echo '{"type":"client-request","rpcId":"cr1","method":"session/create","payload":{"args":{"request":{"cwd":"/data/local/tmp","agentPreset":"standard"}}}}}' > /data/local/tmp/body.json
cat /data/local/tmp/body.json
curl -s -m 5 -X POST -H "Content-Type: application/json" --data-binary @/data/local/tmp/body.json "http://127.0.0.1:$PORT/api/session/create" | head -c 400