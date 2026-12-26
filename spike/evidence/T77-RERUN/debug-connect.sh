#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
PORT=$(grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1 | grep -o "[0-9]*$")
TOKEN=$(grep -o "token=[A-Za-z0-9_-]*" engine-stdout.log | tail -1 | cut -d= -f2)
echo "PORT=$PORT TOKEN=$TOKEN"
curl -sv -D tmp/h.txt "http://127.0.0.1:$PORT/connect?token=$TOKEN" -o tmp/connect.out 2>tmp/connect.err
echo "--- connect headers ---"
cat tmp/h.txt
echo "--- connect body (first 300B) ---"
head -c 300 tmp/connect.out
echo
echo "--- connect err (last 10 lines) ---"
tail -10 tmp/connect.err