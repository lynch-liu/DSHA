#!/system/bin/sh
A=/data/user/0/com.dsh.shell/files/dsh-home
echo "== creds =="
cat "$A/.credentials.yaml" 2>/dev/null || echo NO-CREDS
echo "== adb reverse =="
echo skip