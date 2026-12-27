echo ---app-cred-tail---
tail -3 files/dsh-home/.credentials.yaml
grep -c DEEPSEEK_API_KEY files/dsh-home/.credentials.yaml
echo ---patch-engine-profile---
cat /data/local/tmp/patch-append.yml >> files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
tail -6 files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
echo ---ensure-app-cred-ref---
grep -q DEEPSEEK_API_KEY files/dsh-home/.credentials.yaml || cat /data/local/tmp/cred-append.yaml >> files/dsh-home/.credentials.yaml
tail -2 files/dsh-home/.credentials.yaml