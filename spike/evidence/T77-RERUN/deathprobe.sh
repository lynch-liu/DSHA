#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files/dsh-home || exit 1
echo "== engine-stdout tail (current engine c2766b37) =="
tail -8 engine-stdout.log
echo "== any node/exception lines (last 10) =="
grep -iE "uncaught|unhandled|exception|syntaxerror|fatal" engine-stdout.log | tail -10
echo "== process 3931 death =="
logcat -d -t 3000 | grep -E "3931" | grep -iE "exited|signal|died|kill" | tail -5