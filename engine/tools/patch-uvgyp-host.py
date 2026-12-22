import io
import sys

# deps/uv/uv.gyp 的 libuv 目标声明 toolsets ['host','target']：host 工具集
# 在 win 构建机上编译时，OS 仍是目标 OS=android，gyp 会选 POSIX 平台源
# （src/unix/*），MinGW 无 sys/socket.h 编不过。补丁：win 分支条件加上
# 「host 工具集且 host_os=win」，让 host 编译走 win32 平台源（仅构建树
# 补丁，来源仍为 Node 源码）。

path = sys.argv[1]

with io.open(path, 'r', encoding='utf-8', errors='replace') as f:
    src = f.read()

if 'T001 host toolset patch' in src:
    print('uv.gyp: already patched')
    sys.exit(0)

# 1) win 分支条件：OS=="win" → OS=="win" or (_toolset=="host" and host_os=="win")
old1 = "        [ 'OS==\"win\"', {"
new1 = "        [ 'OS==\"win\" or (_toolset==\"host\" and host_os==\"win\")', { # T001 host toolset patch"
if src.count(old1) != 1:
    print('uv.gyp: win-branch anchor not found or ambiguous, skip patch')
    sys.exit(1)
src = src.replace(old1, new1, 1)

# 2) proctitle.c 条件：排除 host-on-win（posix 源）
old2 = "        [ 'OS in \"linux mac ios android zos openharmony\"', {"
new2 = "        [ 'OS in \"linux mac ios android zos openharmony\" and (_toolset!=\"host\" or host_os!=\"win\")', { # T001 host toolset patch"
if src.count(old2) != 1:
    print('uv.gyp: proctitle anchor not found or ambiguous, skip patch')
    sys.exit(1)
src = src.replace(old2, new2, 1)

with io.open(path, 'w', encoding='utf-8', newline='') as f:
    f.write(src)
print('uv.gyp patched: host toolset on win host uses win32 platform sources')
