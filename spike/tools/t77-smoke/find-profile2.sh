ls -la files/dsh-home | head -8
ls files/dsh-home/profiles 2>/dev/null
find files/engine-3030474175ca8caf/files -maxdepth 4 -name cordis.patch.yml
grep -c t77 files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 2>/dev/null
grep -c t77 files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 2>/dev/null