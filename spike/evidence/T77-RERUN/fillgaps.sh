#!/system/bin/sh
E=/data/user/0/com.dsh.shell/files/engine-238bb8949f003a49
P=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile
mkdir -p $E/node_modules/@dsh-android/plugin-auto-approval/dist
cp /data/user/0/com.dsh.shell/files/engine-a528a840ba2df523/node_modules/@dsh-android/plugin-auto-approval/dist/index.js $E/node_modules/@dsh-android/plugin-auto-approval/dist/index.js
cp /data/user/0/com.dsh.shell/files/engine-a528a840ba2df523/node_modules/@dsh-android/plugin-auto-approval/dist/index.js $E/node_modules/@dsh-android/plugin-auto-approval/index.js
cp /data/user/0/com.dsh.shell/files/engine-a528a840ba2df523/node_modules/@dsh-android/plugin-auto-approval/package.json $E/node_modules/@dsh-android/plugin-auto-approval/package.json
cp /data/local/tmp/live-cordis-patch.yml $E/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
printf "DEEPSEEK_API_KEY=sk-fake-t77-local\n" > $P/.credentials.yaml
echo "== verify =="
grep -c "plugin-auto-approval" $E/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
grep -c llm-deepseek $E/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
cat $P/.credentials.yaml
ls $E/node_modules/@dsh-android/plugin-auto-approval/