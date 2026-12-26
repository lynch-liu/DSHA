#!/system/bin/sh
logcat -d -t 400 | grep -iE "dsh|engine|watchdog|SIGABRT|Fatal signal" | tail -40