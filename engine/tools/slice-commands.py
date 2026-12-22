#!/usr/bin/env python3
"""Slice a ninja command file into N parts and patch host compiles.

ninja -t commands exports one command per line, in dependency order.
For parallel builds the file is split into N contiguous slices; each
slice is executed by engine/tools/ninja-driver.ps1. Host toolset
compiles (obj.host/*, built with the Windows-native MinGW compiler)
need -DUNICODE -D_UNICODE: without UNICODE defined, winnt.h maps
GetModuleHandle to GetModuleHandleA (LPCSTR) while V8 passes wide
string literals — a hard error.

Usage: slice-commands.py <cmd-file> <out-dir> [parts=4]
"""
import io
import os
import sys

UNICODE_OLD = r'\build\mingw64\bin\c++.exe -MMD'
UNICODE_OLD2 = r'\build\mingw64\bin\c.exe -MMD'
UNICODE_NEW = r'\build\mingw64\bin\c++.exe -DUNICODE -D_UNICODE -MMD'
UNICODE_NEW2 = r'\build\mingw64\bin\c.exe -DUNICODE -D_UNICODE -MMD'


def read_lines(path):
    raw = open(path, 'rb').read()
    for bom, enc in ((b'\xff\xfe', 'utf-16-le'), (b'\xef\xbb\xbf', 'utf-8-sig')):
        if raw.startswith(bom):
            text = raw[len(bom):].decode(enc, errors='replace')
            break
    else:
        text = raw.decode('utf-8', errors='replace')
    # strip any mojibake prefix on the first line (UTF-16 export artifact)
    lines = text.splitlines()
    if lines and lines[0] and not all(0x20 <= ord(c) <= 0x7e or c in '\t'
                                    for c in lines[0][:8]):
        lines[0] = lines[0].lstrip(''.join(chr(c) for c in range(0x10000)
                                          if not (0x20 <= c <= 0x7e)))
    return [l for l in lines if l.strip()]


def main():
    src, outdir = sys.argv[1], sys.argv[2]
    parts = int(sys.argv[3]) if len(sys.argv) > 3 else 4
    lines = read_lines(src)
    size = (len(lines) + parts - 1) // parts
    patched = 0
    for w in range(parts):
        chunk = lines[w * size:(w + 1) * size]
        out = []
        for l in chunk:
            if 'obj.host' in l and 'mingw64\\bin\\' in l and 'UNICODE' not in l:
                for old, new in ((UNICODE_OLD, UNICODE_NEW),
                                 (UNICODE_OLD2, UNICODE_NEW2)):
                    if old in l:
                        l = l.replace(old, new, 1)
                        patched += 1
                        break
            out.append(l)
        path = os.path.join(outdir, f'libnode-cmds-{w}.txt')
        with io.open(path, 'w', encoding='utf-8', newline='') as f:
            f.write('\n'.join(out) + '\n')
        print(f'slice {w}: {len(out)} commands -> {path}')
    print(f'slice-commands: {patched} host compile(s) patched with '
          f'-DUNICODE -D_UNICODE')
    return 0


if __name__ == '__main__':
    sys.exit(main())
