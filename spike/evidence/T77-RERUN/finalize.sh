#!/system/bin/sh
F=/data/user/0/com.dsh.shell/files
CUR=$(cat $F/engine-current 2>/dev/null)
echo "engine-current=$CUR"
A=$F/dsh-home/profiles/dsh-mobile/cordis.patch.yml
G=$F/engine-$CUR/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
mkdir -p "$(dirname "$G")"
cp "$A" "$G" && echo CORDIS-SYNC-OK
SRC=$F/engine-238bb8949f003a49/node_modules/@dsh-android/plugin-auto-approval
DST=$F/engine-$CUR/node_modules/@dsh-android/plugin-auto-approval
if [ -d "$SRC" ]; then rm -rf "$DST"; cp -r "$SRC" "$DST" && echo PLUGIN-OK; else echo PLUGIN-SRC-MISSING; fi
printf 'DEEPSEEK_API_KEY=sk-fake-t77-local\n' > $F/dsh-home/profiles/dsh-mobile/.credentials.yaml
printf 'DEEPSEEK_API_KEY=sk-fake-t77-local\n' > $F/engine-$CUR/files/dsh-home/profiles/dsh-mobile/.credentials.yaml
echo "== verify app =="
grep -c auto-approval "$A"; grep -c fake-deepseek "$A"
echo "== verify eng =="
grep -c auto-approval "$G"; grep -c fake-deepseek "$G"
echo "== stdout tail =="
tail -4 $F/dsh-home/engine-stdout.log