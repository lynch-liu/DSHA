# 基线 invoke 验证（真机 d25353bb，OnePlus 7T Pro，Android 12/API31）

APK：shell.apk 213431353 字节，payload sha256=c2766b379b0c9279fbc6b2c85c942671bf26d12711d60ff83d51bbabb8a91365（engine dir engine-c2766b379b0c9279）。
安装：adb push shell.apk → /data/local/tmp/shell.apk；pm install -r；rm files/dsh-home/engine-current（强制 payload 重解包，EngineInstaller.ensure sha16 比对）；force-stop + am start。

## 步骤（run-as com.dsh.shell，cwd files/dsh-home）

1. 取 listen 端口与 token：engine-stdout.log 尾行 dsh web: http://127.0.0.1:<port>/?token=<tok>
2. 认证：GET /connect?token=<tok> → Set-Cookie dsh-auth-<rand>=v2.<jwt>（完整 cookie 串作 Cookie 头）
3. JSON-RPC（POST /api/session/...，body {"type":"client-request","rpcId":"c1","method":"...","payload":{"args":{"request":{...}}}}）：
   - session/create {cwd:"/data/local/tmp"} → sessionId=session-3aaad990-ee58-477d-9e5a-7a807e404f30
   - session/selectModel {sessionId, provider:"deepseek-official", model:"fake-deepseek"} → {"ok":true,...}
   - session/prompt {requestId, sessionId, mode:"queue", content:[{type:"text",text:"call every device tool once"}]}
4. 轮询 session/events 15s。

## 结果

- selectModel：ok（provider id 来自 @deepseek-ai/dsh-llm-deepseek-api-key/lib/index.js:48 const PROVIDER = "deepseek-official"）
- prompt：accepted
- events：全部 14 个设备工具各执行一次（app_launch, app_list, apply_patch, ask_user_question, clipboard_get, contacts_search, cordis_inspect, create_goal, device_status, edit, file_list, file_read, file_write, get_goal, glob, grep, job_kill, job_list, job_output, list_agents）
- turn end reason：{"kind":"tool-calls"}（引擎→fake-llm→工具全链路通）
- EACCES 计数：0（修复前每次 turn/end 均报 link EACCES）
- 引擎日志：14 registered (14 new)

## kill drill（死亡恢复路径）

adb shell "run-as com.dsh.shell sh -c 'am start-service -n com.dsh.shell/.EngineService --ez debug_kill_engine true'"
- 之前：端口 38269 监听
- drill 后：exception 日志，77.4s 后 http://127.0.0.1:38713 重新监听（keepalive alarm 进程级重启成功）

## 备注

- 早期轮次曾被旧 payload 的坏 cordis.patch.yml（CR CR LF + 结构错）与 jsonl EACCES 阻塞，均已修（见 README）。
- 设备争用：device2 于 2026-12-26 09:25:28 装了他们的 APK（engine dir 238bb8949f003a49），覆盖我的 engine dir；kill drill 与息屏测试需在我方装机后复测（screenoff 文档）。
