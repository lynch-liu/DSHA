#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
D=$(ls -d engine-* | tail -1)
echo "engine dir=$D"
echo "persistence export count: $(grep -c SESSION_FORK_INHERITED_COUNT_MISMATCH $D/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js 2>/dev/null)"
echo "cordis llm lines: $(grep -c llm-deepseek files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 2>/dev/null || grep -c llm-deepseek /data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml)"
echo "plugin dir: $(ls /data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/node_modules/@dsh-android/plugin-auto-approval/index.js 2>/dev/null)"
echo "cred: $(grep -c DEEPSEEK_API_KEY /data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/.credentials.yaml 2>/dev/null)"
echo "== last 4 log lines =="
tail -4 engine-stdout.log