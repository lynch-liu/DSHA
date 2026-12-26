#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files || exit 1
CUR=$(cat engine-current)
echo "current=$CUR"
P="node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js"
echo "pers-export-check: $(grep -c SESSION_FORK_INHERITED_COUNT_MISMATCH $CUR/$P)"
echo "pers-export-count: $(grep -c "^export" $CUR/$P)"
echo "flock: $(grep -c "android" $CUR/node_modules/@deepseek-ai/node-addon-system/lib/flock.js)"
echo "cordis-llm: $(grep -c llm-deepseek $CUR/dsh-home/profiles/dsh-mobile/cordis.patch.yml)"