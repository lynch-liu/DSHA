#!/system/bin/sh
A=/data/user/0/com.dsh.shell/files/dsh-home
echo "== grep auto-approval in profile =="
grep -rl "auto-approval" "$A/profiles/dsh-mobile/" 2>/dev/null
echo "== cordis.yml head =="
head -40 "$A/profiles/dsh-mobile/cordis.yml" 2>/dev/null
echo "== t77patches package.json =="
cat /data/local/tmp/t77patches/package.json
echo "== profile node_modules @dsh-android =="
ls "$A/profiles/dsh-mobile/node_modules/@dsh-android/" 2>/dev/null || ls "$A/node_modules/@dsh-android/" 2>/dev/null || echo NONE