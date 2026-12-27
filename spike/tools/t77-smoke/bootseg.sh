cd /data/user/0/com.dsh.shell/files/dsh-home
LAST=$(grep -n 'dsh web:' engine-stdout.log | tail -1 | cut -d: -f1)
START=$((LAST>100?LAST-100:1))
sed -n "${START},$((LAST+30))p" engine-stdout.log | grep -E 'llm-deepseek|model listing|fake-deepseek|listening|web:|agent|preset|ValidationError' | head -25