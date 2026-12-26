#!/system/bin/sh
D=/data/user/0/com.dsh.shell/files/engine-a528a840ba2df523
mkdir -p "$D/node_modules/@dsh-android/plugin-auto-approval/dist"
cp /data/local/tmp/t77patches/auto-approval.js "$D/node_modules/@dsh-android/plugin-auto-approval/dist/index.js"
cp /data/local/tmp/t77patches/package.json "$D/node_modules/@dsh-android/plugin-auto-approval/package.json"
ls -la "$D/node_modules/@dsh-android/plugin-auto-approval/dist/"
grep -c allowed-once "$D/node_modules/@dsh-android/plugin-auto-approval/dist/index.js"
echo INSTALLED