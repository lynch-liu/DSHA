#!/system/bin/sh
F=/data/user/0/com.dsh.shell/files/engine-a528a840ba2df523/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js
ls -la "$F"
stat "$F" | head -3
cp /data/local/tmp/pristine-persistence.js "$F" && echo CP-OK
ls -la "$F"