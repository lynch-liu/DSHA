#!/system/bin/sh
logcat -d -t 1200 | grep -E "09:27:1[5-9]|09:27:3[0-6]" | grep -viE "adbd|PeopleSpace|UsageStats|TheiaManager" | head -40