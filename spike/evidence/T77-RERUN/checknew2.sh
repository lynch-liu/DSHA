#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files || exit 1
cat engine-last-failure.txt
echo ===
ls engine-a528a840ba2df523/node_modules/@deepseek-ai/ 2>/dev/null | head -30
echo ===
ls engine-a528a840ba2df523/node_modules/@deepseek-ai/ 2>/dev/null | grep -iE "persist|flock|addon"
echo ===
ls engine-a528a840ba2df523/dsh-home/profiles/dsh-mobile/ 2>/dev/null