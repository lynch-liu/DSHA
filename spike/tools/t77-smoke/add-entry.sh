cd /data/user/0/com.dsh.shell/files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile
grep -q 'plugin-auto-approval' cordis.patch.yml || printf '%s\n' '- insert:' '  - id: auto-approval' "    name: '@dsh-android/plugin-auto-approval'" >> cordis.patch.yml
tail -4 cordis.patch.yml