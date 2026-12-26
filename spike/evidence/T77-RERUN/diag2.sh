echo === LOGCAT 200 ===; logcat -d -t 200 | grep -iE 'dsh|AndroidRuntime|node|FATAL|Error' | tail -40
echo === CRASH ===; logcat -b crash -d -t 20 | tail -10
echo === ADBJ ===; run-as com.dsh.shell sh -c 'ls -la /data/user/0/com.dsh.shell/files/engine-fb43d3313b68f8d1/ | head'