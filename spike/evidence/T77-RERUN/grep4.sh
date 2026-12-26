#!/system/bin/sh
cd /data/data/com.dsh.shell/files || exit 1
echo "== top-level patch =="
grep -n -A8 "llm-deepseek" dsh-home/profiles/dsh-mobile/cordis.patch.yml | head -14
echo "== engine-dir patch =="
grep -n -A8 "llm-deepseek" engine-4e4991f792f16bf6/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml 2>/dev/null | head -14
echo "== engine dirs =="
ls -d engine-*