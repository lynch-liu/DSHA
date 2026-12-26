settings put secure enabled_accessibility_services ''; settings put secure accessibility_enabled 0
am start -n com.dsh.shell/.MainActivity
for i in 1 2 3 4 5 6; do sleep 5; echo "t=$((i*5))s pid=$(pidof com.dsh.shell)"; done
run-as com.dsh.shell sh -c 'tail -3 /data/user/0/com.dsh.shell/files/dsh-home/engine-stdout.log'