#!/system/bin/sh
for d in engine-650edc6614140fe7 engine-53e8573a82035acc engine-4e4991f792f16bf6; do
  echo "== $d =="
  grep -c auto-approval /data/user/0/com.dsh.shell/files/$d/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 2>/dev/null || echo none
done
echo "== t77patches yml? =="
ls /data/local/tmp/t77patches/