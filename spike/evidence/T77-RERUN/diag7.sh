am start -n com.dsh.shell/.MainActivity
for i in 1 2 3 4 5 6; do
  sleep 5
  echo "--- t=$((i*5))s pid=$(pidof com.dsh.shell)"
  run-as com.dsh.shell sh -c 'tail -2 /data/user/0/com.dsh.shell/files/dsh-home/engine-stdout.log'
done
echo === LOGCAT ===; logcat -d -t 300 | grep -iE 'dsh|AndroidRuntime|FATAL|SyntaxError|Error' | tail -30