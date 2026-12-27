cd files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile
cp cordis.patch.yml cordis.patch.yml.bak
sed -i '/baseURL: http:\/\/127.0.0.1:8787/a\\    models:\n    - fake-deepseek' cordis.patch.yml
grep -n -A3 'llm-deepseek' cordis.patch.yml | tail -8