#!/system/bin/sh
ENG=files/engine-5a31f29e257466c4
P=/data/local/tmp/t77patches
T=files/tmp
mkdir -p $T
set -e
cp $P/flock-patch.js $ENG/node_modules/@deepseek-ai/node-addon-system/lib/flock.js
chmod 644 $ENG/node_modules/@deepseek-ai/node-addon-system/lib/flock.js
cp $P/installed-persistence.js $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js
chmod 644 $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js
mkdir -p $ENG/node_modules/@dsh-android/plugin-auto-approval
cp $P/auto-approval.js $ENG/node_modules/@dsh-android/plugin-auto-approval/index.js
cp $P/package.json $ENG/node_modules/@dsh-android/plugin-auto-approval/package.json
chmod 644 $ENG/node_modules/@dsh-android/plugin-auto-approval/index.js $ENG/node_modules/@dsh-android/plugin-auto-approval/package.json
sed 's|http://10.0.2.2:8787|http://127.0.0.1:8787|' $P/patch-append.yml > $T/patch-append.rel.yml
for F in $ENG/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml files/dsh-home/profiles/dsh-mobile/cordis.patch.yml; do
  if grep -q 'plugin-auto-approval' $F; then echo "skip $F (already patched)"; else cat $F $T/patch-append.rel.yml > $T/cp.new && cp $T/cp.new $F && chmod 644 $F && echo "patched $F"; fi
done
if grep -q 'DEEPSEEK_API_KEY' files/dsh-home/.credentials.yaml; then echo "cred skip"; else cat files/dsh-home/.credentials.yaml $P/cred-append.yaml > $T/cred.new && cp $T/cred.new files/dsh-home/.credentials.yaml && chmod 600 files/dsh-home/.credentials.yaml && echo "cred appended"; fi
echo APPLY_OK
