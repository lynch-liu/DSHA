PORT=$(grep -o 'http://127.0.0.1:[0-9]*' files/dsh-home/engine-stdout.log | tail -1 | grep -o '[0-9]*$')
TOKEN=$(grep -o 'token=[A-Za-z0-9_-]*' files/dsh-home/engine-stdout.log | tail -1 | cut -d= -f2)
curl -s -D files/tmp-h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o /dev/null
grep -i "^set-cookie:" files/tmp-h.txt | sed "s/^[Ss]et-[Cc]ookie: //" | cut -d";" -f1 > files/ck.txt
cat files/ck.txt