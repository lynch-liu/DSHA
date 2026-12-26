#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files || exit 1
echo "current=$(cat engine-current)"
ls -dt engine-* | head -5
ls -la engine-current