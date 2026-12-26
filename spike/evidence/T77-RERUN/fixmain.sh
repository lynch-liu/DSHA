#!/system/bin/sh
P=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/node_modules/@dsh-android/plugin-auto-approval
cp "$P/dist/index.js" "$P/index.js"
ls -la "$P"
grep -c allowed-once "$P/index.js"