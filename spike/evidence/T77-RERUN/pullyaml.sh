#!/system/bin/sh
A=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
B=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml.bak
cat "$A"; echo "===ENGINE===";
cat /data/user/0/com.dsh.shell/files/engine-238bb8949f003a49/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
echo "===BAK==="; cat "$B" 2>/dev/null || echo NOBAK