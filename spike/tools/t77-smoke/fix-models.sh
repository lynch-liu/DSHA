cd files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile
sed -i '73,74d' cordis.patch.yml
sed -i '72a\    models:\n    - fake-deepseek' cordis.patch.yml
sed -n '68,78p' cordis.patch.yml