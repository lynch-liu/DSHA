#!/system/bin/sh
D=/data/user/0/com.dsh.shell/files/engine-a528a840ba2df523
grep -rl "auto-approval" "$D/node_modules/@deepseek-ai/dsh-mobile/" 2>/dev/null | head -5
grep -rl "auto-approval" "$D/node_modules/@deepseek-ai/dsh-base/" 2>/dev/null | head -5
echo "== profile pkg =="
cat /data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/package.json
echo "== profile node_modules plugin-auto-approval =="
ls -la /data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/node_modules/@dsh-android/plugin-auto-approval/ 2>/dev/null
ls -la /data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/node_modules/@dsh-android/plugin-auto-approval/dist 2>/dev/null