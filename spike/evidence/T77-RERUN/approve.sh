#!/system/bin/sh
P=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile
E=/data/user/0/com.dsh.shell/files/engine-238bb8949f003a49
cat /data/local/tmp/approval-append.yml >> $P/cordis.patch.yml
cat /data/local/tmp/approval-append.yml >> $E/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
echo "app-level auto-approval: $(grep -c auto-approval $P/cordis.patch.yml)"
echo "engine-level auto-approval: $(grep -c auto-approval $E/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml)"
echo "app-level model: $(grep -c fake-deepseek $P/cordis.patch.yml)"
echo "engine-level model: $(grep -c fake-deepseek $E/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml)"