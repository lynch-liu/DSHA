#!/system/bin/sh
for i in $(seq 1 20); do
  P=$(cd /data/user/0/com.dsh.shell/files/dsh-home && grep -o "http://127.0.0.1:[0-9]*" engine-stdout.log | tail -1)
  if [ -n "$P" ]; then echo "$P"; exit 0; fi
  sleep 2
done
echo NO_LISTEN