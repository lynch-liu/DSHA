PORT=$(grep -o 'http://127.0.0.1:[0-9]*' files/dsh-home/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
COOKIE=$(grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1)
echo '== prompt =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @/data/local/tmp/body-prompt.json "http://127.0.0.1:$PORT/api/session/prompt" | head -c 300
echo
sleep 15
echo '== session dir =='
ls files/dsh-home/sessions/--data-local-tmp--/session-e77dd96b-a87a-4b68-8714-4720c57b35c5/
echo '== events tail =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" --data-binary @/data/local/tmp/body-events.json "http://127.0.0.1:$PORT/api/session/events" | tail -c 1600
echo
rm files/tmp-h.txt