#!/system/bin/sh
logcat -d -g | head -3
logcat -d -t 3000 | grep "watchdog" | tail -30