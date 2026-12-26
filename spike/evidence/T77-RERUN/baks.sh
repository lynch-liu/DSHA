#!/system/bin/sh
A=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile
for f in cordis.patch.yml.bak cordis.patch.yml.t73bak cordis.patch.yml.t73bak2; do
  echo "== $f: $(grep -c auto-approval $A/$f 2>/dev/null) =="
done
grep -n "auto-approval" $A/cordis.patch.yml.bak $A/cordis.patch.yml.t73bak $A/cordis.patch.yml.t73bak2 2>/dev/null | head -10