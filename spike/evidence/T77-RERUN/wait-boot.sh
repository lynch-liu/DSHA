#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
for i in $(seq 1 20); do
  N=$(grep -c "dsh web" engine-stdout.log)
  if [ "$N" -gt 1424 ]; then echo "BOOTED lines=$N"; break; fi
  sleep 2
done
grep "dsh web" engine-stdout.log | tail -1