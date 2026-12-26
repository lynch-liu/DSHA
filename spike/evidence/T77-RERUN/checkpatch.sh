#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files || exit 1
CUR=$(cat engine-current 2>/dev/null)
echo "current=$CUR"
echo "== cordis.patch.yml in current engine dir =="
grep -c "llm-deepseek" engine-$CUR/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 2>/dev/null || echo MISSING
echo "== dsh-home cordis.patch.yml =="
grep -c "llm-deepseek" dsh-home/profiles/dsh-mobile/cordis.patch.yml 2>/dev/null || echo MISSING
echo "== flock patched? =="
grep -c "android" engine-$CUR/node_modules/@deepseek-ai/node-addon-system/lib/flock.js 2>/dev/null || echo NO-FLOCK
echo "== engine-current mtime =="
ls -la engine-current