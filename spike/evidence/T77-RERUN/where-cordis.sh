#!/system/bin/sh
APP=/data/user/0/com.dsh.shell/files
D=$APP/engine-a528a840ba2df523
echo "== app-level cordis =="
grep -c llm-deepseek "$APP/dsh-home/profiles/dsh-mobile/cordis.patch.yml" 2>/dev/null || echo MISSING-APP
echo "== engine files-level cordis =="
grep -c llm-deepseek "$D/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml" 2>/dev/null || echo MISSING-ENGINE-FILES
echo "== @dsh-android in engine node_modules =="
ls "$D/node_modules/@dsh-android/"
echo "== auto-approval dist =="
ls "$D/node_modules/@dsh-android/plugin-auto-approval/dist/" 2>/dev/null || echo NO-DIST
echo "== app-level dsh-home cordis =="
ls "$APP/dsh-home/profiles/dsh-mobile/"