#!/system/bin/sh
P=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
echo "== total lines =="
wc -l "$P"
echo "== lines 55-80 =="
sed -n "55,80p" "$P"
echo "== tail 8 raw =="
tail -8 "$P"