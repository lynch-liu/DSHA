#!/system/bin/sh
cd /data/data/com.dsh.shell/files/dsh-home || exit 1
grep -n "t77-req-13\|session/prompt\|prompt accepted\|agent\|turn" engine-stdout.log | tail -15
echo ---LOGCAT---
logcat -d -t 300 | grep -iE "CapabilityHub|agent|session|llm|tool" | tail -20