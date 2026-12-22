import io
import sys

# MinGW 的 winnt.h 把 RotateLeft/Right 8/16/32/64 定义成宏（_rotr 等），
# 与 V8 bits.h 里同名 constexpr 函数冲突（MSVC 无此宏，故上游无此问题）。
# 构建树内补丁：函数定义前 undef 掉这些宏（仅构建树补丁，来源仍为 Node 源码）。

path = sys.argv[1]

with io.open(path, 'r', encoding='utf-8', errors='replace') as f:
    src = f.read()

anchor = '// Precondition: 0 <= shift < 32\ninline constexpr uint32_t RotateRight32('
if src.count(anchor) != 1:
    print('bits.h: anchor not found or ambiguous, skip patch')
    sys.exit(0)
if 'T001 host-toolset patch' in src:
    print('bits.h: already patched')
    sys.exit(0)

block = (
    '// T001 host-toolset patch: MinGW winnt.h #defines Rotate* as macros.\n'
    '// Undef them so the constexpr functions below are not shadowed.\n'
    '#ifdef RotateLeft8\n'
    '#undef RotateLeft8\n'
    '#endif\n'
    '#ifdef RotateLeft16\n'
    '#undef RotateLeft16\n'
    '#endif\n'
    '#ifdef RotateRight8\n'
    '#undef RotateRight8\n'
    '#endif\n'
    '#ifdef RotateRight16\n'
    '#undef RotateRight16\n'
    '#endif\n'
    '#ifdef RotateLeft32\n'
    '#undef RotateLeft32\n'
    '#endif\n'
    '#ifdef RotateLeft64\n'
    '#undef RotateLeft64\n'
    '#endif\n'
    '#ifdef RotateRight32\n'
    '#undef RotateRight32\n'
    '#endif\n'
    '#ifdef RotateRight64\n'
    '#undef RotateRight64\n'
    '#endif\n'
)

src = src.replace(anchor, block + anchor, 1)

with io.open(path, 'w', encoding='utf-8', newline='') as f:
    f.write(src)
print('bits.h patched: Rotate* macros undefed (MinGW host toolset)')
