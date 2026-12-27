ls files/engine-3030474175ca8caf | head -20
find files/engine-3030474175ca8caf -maxdepth 3 -name cordis.patch.yml | head -5
ls files/engine-3030474175ca8caf/profiles 2>/dev/null
grep -rl llm-deepseek files/engine-3030474175ca8caf/profiles 2>/dev/null | head -3