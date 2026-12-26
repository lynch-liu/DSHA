#!/system/bin/sh
D=/data/user/0/com.dsh.shell/files/engine-a528a840ba2df523
grep -c android "$D/node_modules/@deepseek-ai/node-addon-system/lib/flock.js"
grep -c "approval" "$D/node_modules/@dsh-android/plugin-auto-approval/dist/index.js" 2>/dev/null || echo NO-APPROVAL-FILE
ls "$D/node_modules/@dsh-android/" 2>/dev/null
grep -c SESSION_FORK_INHERITED_COUNT_MISMATCH "$D/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js"
grep -c llm-deepseek "$D/dsh-home/profiles/dsh-mobile/cordis.patch.yml"