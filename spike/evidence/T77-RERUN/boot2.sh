#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== tail 6 =="
tail -6 engine-stdout.log
echo "== did-not-activate in this boot? =="
tail -30 engine-stdout.log | grep -c "did not activate"