cat files/dsh-home/.home-sync
echo ---engine-profile-tail---
tail -5 files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
echo ---engine-cred-tail---
tail -3 files/engine-3030474175ca8caf/files/dsh-home/.credentials.yaml
wc -l files/engine-3030474175ca8caf/files/dsh-home/.credentials.yaml