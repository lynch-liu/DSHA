#!/system/bin/sh
T=/data/user/0/com.dsh.shell/files/tmp
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== create.json =="
cat $T/create.json 2>/dev/null | head -c 500
echo
echo "== last dsh web =="
grep "dsh web" engine-stdout.log | tail -2
echo "== last 8 log lines =="
tail -8 engine-stdout.log
echo "== ARGV count =="
grep -c ARGV engine-stdout.log