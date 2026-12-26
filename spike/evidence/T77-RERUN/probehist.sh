#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== probe results (last 15) =="
grep "watchdog probe :" engine-stdout.log | tail -15
echo "== alive verdicts (last 10) =="
grep "watchdog: engine alive" engine-stdout.log | tail -10
echo "== constants =="
grep -n "WATCHDOG_INTERVAL_MS|WATCHDOG_PROBE_TIMEOUT_MS|WATCHDOG_CONFIRM_DELAY_MS" /data/local/tmp/../nothing 2>/dev/null