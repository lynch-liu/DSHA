ls -t /data/tombstones/ 2>/dev/null | head -5
echo === CRASHBUF ===; logcat -b crash -d -t 30 | tail -12