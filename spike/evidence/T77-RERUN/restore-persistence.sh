#!/system/bin/sh
ENG=files/engine-5a31f29e257466c4
cp /data/local/tmp/persistence-orig.js $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js
chmod 644 $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js
echo "restored size: $(run-as-size)"
echo RESTORE_OK
