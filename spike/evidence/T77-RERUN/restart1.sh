am start -n com.dsh.shell/.MainActivity
echo started; sleep 50
echo === PIDOF ===; pidof com.dsh.shell
echo === ENGINE ===; run-as com.dsh.shell sh -c 'cat /data/user/0/com.dsh.shell/files/engine-current'
echo === STDOUT ===; run-as com.dsh.shell sh -c 'tail -6 /data/user/0/com.dsh.shell/files/dsh-home/engine-stdout.log'