echo === MANUAL WITH DSH_HOME ===
run-as com.dsh.shell sh -c 'cd /data/user/0/com.dsh.shell/files/engine-fb43d3313b68f8d1 && DSH_HOME=/data/user/0/com.dsh.shell/files/dsh-home ./node-runner.sh bin/dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open > /data/user/0/com.dsh.shell/files/manual-engine2.log 2>&1 &'
sleep 15
run-as com.dsh.shell sh -c 'tail -25 /data/user/0/com.dsh.shell/files/manual-engine2.log'