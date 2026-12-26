#!/system/bin/sh
cd files/engine-5a31f29e257466c4 || exit 1
nohup /system/bin/app_process64 bin/dsh.mjs --profile dsh-mobile --host 127.0.0.1 --port 19327 --no-open > /data/data/com.dsh.shell/files/dsh-home/tmp/standalone.log 2>&1 &
echo started