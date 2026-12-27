cd files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile
sed -i 's|http://10.0.2.2:8787|http://127.0.0.1:8787|' cordis.patch.yml
grep -n '8787' cordis.patch.yml