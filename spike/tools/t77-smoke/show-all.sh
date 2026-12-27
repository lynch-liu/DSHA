grep -nE 'agent|llm|model|tool|prompt|turn|error|Error|warn' files/dsh-home/engine-stdout.log | grep -v 'authentication\|remote-connection' | tail -20
echo ---
tail -3 files/dsh-home/engine-stdout.log