#!/system/bin/sh
B=/data/local/tmp/cordis-fixed.b64
A=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
G=/data/user/0/com.dsh.shell/files/engine-238bb8949f003a49/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
base64 -d "$B" > "$A" && echo APP-OK
base64 -d "$B" > "$G" && echo ENG-OK
echo "== app tail =="; tail -3 "$A"
echo "== app grep =="; grep -c auto-approval "$A"; grep -c fake-deepseek "$A"
echo "== eng grep =="; grep -c auto-approval "$G"; grep -c fake-deepseek "$G"