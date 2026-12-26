#!/system/bin/sh
echo "== live cordis.patch.yml =="
cat /data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
echo "== app node_modules @dsh-android =="
ls /data/user/0/com.dsh.shell/files/dsh-home/node_modules/@dsh-android/ 2>/dev/null
echo "== engine files-level cordis.patch.yml =="
cat /data/user/0/com.dsh.shell/files/engine-a528a840ba2df523/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml