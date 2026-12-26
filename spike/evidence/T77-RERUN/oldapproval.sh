#!/system/bin/sh
for d in engine-650edc6614140fe7 engine-53e8573a82035acc; do
  echo "== $d =="
  ls -la /data/user/0/com.dsh.shell/files/$d/node_modules/@dsh-android/plugin-auto-approval/dist/ 2>/dev/null || echo none
done