#!/system/bin/sh
E=/data/user/0/com.dsh.shell/files/engine-238bb8949f003a49
P=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile
echo "== engine-level cordis auto-approval =="
grep -c "plugin-auto-approval" $E/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
echo "== engine-level cred =="
ls -la $E/files/dsh-home/profiles/dsh-mobile/.credentials.yaml 2>&1
echo "== app-level cred =="
ls -la $P/.credentials.yaml 2>&1
echo "== plugin in engine node_modules =="
ls $E/node_modules/@dsh-android/plugin-auto-approval/ 2>&1