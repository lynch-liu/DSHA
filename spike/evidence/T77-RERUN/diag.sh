echo === PIDOF ===
pidof com.dsh.shell
echo === CRASH BUFFER ===
logcat -b crash -d -t 60 | tail -40
echo === MAIN TAIL ===
logcat -d -t 120 | grep -iE 'dsh|Engine' | tail -30
echo === FILES DIR ===
run-as com.dsh.shell sh -c 'ls /data/user/0/com.dsh.shell/files/ | grep -E "engine|stdout"'