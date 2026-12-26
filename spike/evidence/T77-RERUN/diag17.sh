echo === MANUAL ENGINE RUN ===
run-as com.dsh.shell sh -c 'cd /data/user/0/com.dsh.shell/files/engine-fb43d3313b68f8d1 && ./node-runner.sh bin/dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 0 --no-open > /data/user/0/com.dsh.shell/files/manual-engine.log 2>&1 &'
sleep 12
run-as com.dsh.shell sh -c 'cat /data/user/0/com.dsh.shell/files/manual-engine.log'