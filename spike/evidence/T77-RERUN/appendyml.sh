#!/system/bin/sh
A=/data/user/0/com.dsh.shell/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
D=/data/user/0/com.dsh.shell/files/engine-a528a840ba2df523/files/dsh-home/profiles/dsh-mobile/cordis.patch.yml
grep -q "auto-approval" "$A" || cat /data/local/tmp/approval-append.yml >> "$A"
grep -q "auto-approval" "$D" || cat /data/local/tmp/approval-append.yml >> "$D"
echo "app-level: $(grep -c auto-approval $A) auto-approval, $(grep -c llm-deepseek $A) llm, $(grep -c agent-default-model $A) adm"
echo "engine-level: $(grep -c auto-approval $D) auto-approval, $(grep -c llm-deepseek $D) llm, $(grep -c agent-default-model $D) adm"