wc -l files/dsh-home/engine-stdout.log
tail -8 files/dsh-home/engine-stdout.log
ls files/dsh-home/logs 2>/dev/null
find files/dsh-home -name '*.log' -newer files/dsh-home/engine-stdout.log 2>/dev/null | head