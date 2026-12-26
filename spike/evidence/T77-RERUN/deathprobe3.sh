#!/system/bin/sh
echo "== lmk/lowmemory =="
logcat -d -t 2000 | grep -iE "lowmemorykiller|lmkd|low memory|am_kill|amon" | tail -10
echo "== pid 6899 death lines =="
logcat -d -t 2000 | grep -E "6899" | grep -iE "died|signal|kill|exit" | tail -8
echo "== am_anr / FATAL =="
logcat -d -t 2000 | grep -iE "FATAL EXCEPTION|AndroidRuntime|ANR " | tail -6