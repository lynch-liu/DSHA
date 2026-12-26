#!/system/bin/sh
echo "== enabled_accessibility_services =="
settings get secure enabled_accessibility_services
echo "== accessibility_enabled =="
settings get secure accessibility_enabled
echo "== dsh in dumpsys =="
dumpsys accessibility | grep -i dsh | head -5
echo "== accessibility services list =="
dumpsys accessibility | grep -iE "Service| Bound" | head -12