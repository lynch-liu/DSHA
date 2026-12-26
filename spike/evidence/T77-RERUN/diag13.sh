am start -n com.dsh.shell/.MainActivity
sleep 8
logcat -d -t 400 | grep -A12 'DSHSHELL: engine started' | tail -60
echo === ALL DSHSHELL ===; logcat -d -t 400 | grep -i 'DSHSHELL' | tail -30