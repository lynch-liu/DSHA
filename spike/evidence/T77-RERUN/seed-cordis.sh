#!/system/bin/sh
cd /data/user/0/com.dsh.shell || exit 1
CUR=$(cat files/engine-current)
cp /data/local/tmp/live-cordis-patch.yml files/engine-$CUR/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
chmod 644 files/engine-$CUR/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
grep -c llm-deepseek files/engine-$CUR/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
echo CORDIS_OK