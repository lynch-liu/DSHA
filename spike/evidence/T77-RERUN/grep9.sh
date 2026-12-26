#!/system/bin/sh
cd /data/data/com.dsh.shell/files/engine-4e4991f792f16bf6/node_modules/@deepseek-ai/dsh-client-connection/lib/types || exit 1
grep -n "api/session\|channel\|rpcFetchHandler" rpc-host.js | head -20