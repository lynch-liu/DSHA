#!/system/bin/sh
P=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile
E=/data/user/0/com.dsh.shell/files/engine-238bb8949f003a49
echo "== app-level cordis (tail 20) =="
tail -20 $P/cordis.patch.yml
echo "== approval-append source =="
cat /data/local/tmp/approval-append.yml 2>/dev/null || ls /data/local/tmp/ | grep -i approval