#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files || exit 1
echo "current=$(cat engine-current)"
echo "dsh-home llm-deepseek: $(grep -c llm-deepseek dsh-home/profiles/dsh-mobile/cordis.patch.yml)"
echo "cred: $(grep -c DEEPSEEK_API_KEY dsh-home/.credentials.yaml 2>/dev/null || echo MISSING)"
echo "engine dir flock: $(grep -c android engine-53e8573a82035acc/node_modules/@deepseek-ai/node-addon-system/lib/flock.js 2>/dev/null || echo NO)"
echo "engine dir persist: $(ls engine-53e8573a82035acc/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js 2>/dev/null || echo MISSING)"