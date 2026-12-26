#!/system/bin/sh
logcat -d -t 3000 | grep -E " 6899 | 7037 | 6899  |com.dsh.shell" | grep -viE "adbd|Oplus|Atlas|DeepThinker" | tail -30