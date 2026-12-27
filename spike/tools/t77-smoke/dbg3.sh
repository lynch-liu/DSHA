cd /data/user/0/com.dsh.shell/files/dsh-home
curl -s -D files/hdr.txt "http://127.0.0.1:42079/connect?token=l14FAfF9lIrklNdjgmjI4CcFrIORK0n2gipeBeba40E" -o files/body.bin
echo rc=$?
ls -la files/hdr.txt files/body.bin 2>&1
cat files/hdr.txt