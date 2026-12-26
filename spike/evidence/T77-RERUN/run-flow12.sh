run-as com.dsh.shell sh -c 'cd /data/user/0/com.dsh.shell/files/dsh-home && sh /data/local/tmp/flow12.sh > /data/user/0/com.dsh.shell/files/flow12-out.txt 2>&1'
sleep 5
run-as com.dsh.shell sh -c 'cat /data/user/0/com.dsh.shell/files/flow12-out.txt'