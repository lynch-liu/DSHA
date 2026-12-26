#!/system/bin/sh
logcat -d -t 400 | grep -iE "SIGABRT|init_called|dsh\[|FATAL|AndroidRuntime| Tombstone|signal |backtrace" | tail -25