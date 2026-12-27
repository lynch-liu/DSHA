grep -n 'ARGV' files/dsh-home/engine-stdout.log | tail -1
n=$(grep -n 'ARGV' files/dsh-home/engine-stdout.log | tail -1 | cut -d: -f1)
sed -n "${n},\$p" files/dsh-home/engine-stdout.log