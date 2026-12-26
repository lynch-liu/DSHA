am start -n com.dsh.shell/.MainActivity
sleep 10
logcat -d -t 800 | grep ' 13949 ' | tail -40
echo === KILLS ===; logcat -d -t 800 | grep -iE 'lowmemory|killing|kill.*dsh|died' | tail -10