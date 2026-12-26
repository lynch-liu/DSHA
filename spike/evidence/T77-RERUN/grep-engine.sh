#!/system/bin/sh
cd /data/data/com.dsh.shell/files/dsh-home || exit 1
grep -n -iE "error|fail|exception|3c34db0a|session/prompt|agent turn|llm" engine-stdout.log | tail -30