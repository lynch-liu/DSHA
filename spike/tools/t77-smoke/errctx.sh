grep -n 'Fiber.resolveConfig' files/dsh-home/engine-stdout.log | head -3
L=$(grep -n 'Fiber.resolveConfig' files/dsh-home/engine-stdout.log | head -1 | cut -d: -f1)
sed -n "$((L-25)),$((L+5))p" files/dsh-home/engine-stdout.log