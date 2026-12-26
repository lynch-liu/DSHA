#!/system/bin/sh
P=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile
echo "== profile dir =="
ls -la $P 2>&1 | head -25
echo "== engine dir persistence =="
grep -c SESSION_FORK_INHERITED_COUNT_MISMATCH /data/user/0/com.dsh.shell/files/engine-238bb8949f003a49/node_modules/@deepseek-ai/dsh-session-persistence/lib/index.js
echo "== engine-level cordis =="
grep -c llm-deepseek /data/user/0/com.dsh.shell/files/engine-238bb8949f003a49/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 2>/dev/null
echo "== files tree top =="
ls /data/user/0/com.dsh.shell/files/ 2>&1