#!/system/bin/sh
P=files/tmp/t77patches
cd /data/data/com.dsh.shell || exit 1
ls $P | head -3
for ENG in files/engine-*; do
  [ -d "$ENG/node_modules/@deepseek-ai/node-addon-system/lib" ] || continue
  echo "== $ENG =="
  cp $P/flock-patch.js $ENG/node_modules/@deepseek-ai/node-addon-system/lib/flock.js && chmod 644 $ENG/node_modules/@deepseek-ai/node-addon-system/lib/flock.js && echo flock-ok
  cp $P/installed-persistence.js $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js && chmod 644 $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js && echo persist-ok
  mkdir -p $ENG/node_modules/@dsh-android/plugin-auto-approval
  cp $P/auto-approval.js $ENG/node_modules/@dsh-android/plugin-auto-approval/index.js
  cp $P/package.json $ENG/node_modules/@dsh-android/plugin-auto-approval/package.json
  chmod 644 $ENG/node_modules/@dsh-android/plugin-auto-approval/index.js $ENG/node_modules/@dsh-android/plugin-auto-approval/package.json && echo approval-ok
done
echo PATCH3_OK