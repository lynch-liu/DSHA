cd files/engine-3030474175ca8caf/files/dsh-home/profiles/dsh-mobile
sed -i '73,74d' cordis.patch.yml
sed -i '72a\    models:\n    - id: fake-deepseek\n      name: fake-deepseek\n      description: t77 local fake model\n      contextWindow: 131072\n      maxTokens: 8192' cordis.patch.yml
sed -n '68,82p' cordis.patch.yml