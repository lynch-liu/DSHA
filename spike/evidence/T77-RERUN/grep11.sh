#!/system/bin/sh
cd /data/data/com.dsh.shell/files/engine-4e4991f792f16bf6 || exit 1
grep -rln "rpcFetchHandler\|installFetchRoute\|registerFetch" node_modules/@deepseek-ai/dsh-client-connection/lib node_modules/@deepseek-ai/dsh-web/lib 2>/dev/null | head -8
echo ===
grep -rn "session/events" node_modules/@deepseek-ai/dsh-client-connection/lib/types/rpc-host.js | head -5