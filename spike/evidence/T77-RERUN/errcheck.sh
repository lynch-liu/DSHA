#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== errors after 37933 boot (line 2619+) =="
sed -n "2619,2700p" engine-stdout.log | grep -iE "error|fail|EACCES|denied|exception|abort" | head -20
echo "== last 15 lines =="
tail -15 engine-stdout.log