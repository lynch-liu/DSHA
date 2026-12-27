cd /data/data/com.dsh.shell/files/dsh-home
curl -sv "http://127.0.0.1:42079/connect?token=l14FAfF9lIrklNdjgmjI4CcFrIORK0n2gipeBeba40E" -o /dev/null 2> files/curl-err.txt
echo rc=$?
head -20 files/curl-err.txt