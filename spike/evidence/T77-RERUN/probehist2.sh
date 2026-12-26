#!/system/bin/sh
logcat -d | grep -E "watchdog probe .*->|watchdog: engine alive" | tail -25