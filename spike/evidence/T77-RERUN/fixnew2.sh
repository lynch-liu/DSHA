#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files || exit 1
CUR=$(cat engine-current)
P="$CUR/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js"
cp /data/local/tmp/pristine-persistence.js "$P" && echo CP-OK
echo "pers-export: $(grep -c SESSION_FORK_INHERITED_COUNT_MISMATCH "$P")"
mkdir -p "$CUR/dsh-home/profiles/dsh-mobile"
cp /data/local/tmp/live-cordis-patch.yml "$CUR/dsh-home/profiles/dsh-mobile/cordis.patch.yml" && echo CORDIS-OK
echo "cordis-llm: $(grep -c llm-deepseek "$CUR/dsh-home/profiles/dsh-mobile/cordis.patch.yml")"
echo "flock: $(grep -c android "$CUR/node_modules/@deepseek-ai/node-addon-system/lib/flock.js)"
echo DONE