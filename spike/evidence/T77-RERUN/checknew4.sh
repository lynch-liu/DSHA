#!/system/bin/sh
cd /data/user/0/com.dsh.shell/files || exit 1
echo "== last-failure =="; cat engine-last-failure.txt
echo "== deeppkg =="; ls engine-a528a840ba2df523/node_modules/@deepseek-ai/ | head -40
echo "== persist/flock =="; ls engine-a528a840ba2df523/node_modules/@deepseek-ai/ | grep -iE "persist|flock|addon"
echo "== top =="; ls engine-a528a840ba2df523/
echo "== stdout =="; tail -5 engine-a528a840ba2df523/engine-stdout.log 2>/dev/null || echo NO-STDOUT