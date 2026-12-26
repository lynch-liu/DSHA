#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files || exit 1
cat engine-last-failure.txt; echo ===
ls engine-a528a840ba2df523/node_modules/@deepseek-ai/ | head -40; echo ===
ls engine-a528a840ba2df523/node_modules/@deepseek-ai/ | grep -iE "persist|flock|addon"; echo ===
ls engine-a528a840ba2df523/dsh-home/profiles/dsh-mobile/; echo ===
tail -5 engine-a528a840ba2df523/engine-stdout.log