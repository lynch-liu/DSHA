#!/system/bin/sh
ENG=files/engine-5a31f29e257466c4
cp /data/local/tmp/persistence-fixed.js $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js
chmod 644 $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js
echo "materializePosix count: $(grep -c materializePosix $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js)"
echo "export check: $(grep -c SESSION_FORK_INHERITED_COUNT_MISMATCH $ENG/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js)"
echo FIXED_OK
