#!/usr/bin/env python3
"""Post-configure ninja fixups for Node cross-compile builds on Windows.

1) Duplicate build statements: gyp's ninja generator emits one build
   statement per target file. When a target is shared between the host
   toolset (obj.host/...) and the target toolset (obj/...), both ninja
   files declare a build rule for the same output (e.g.
   gen/inspector-generated-output-root/src/js_protocol.stamp) and ninja
   aborts with "multiple rules generate ...". The host toolset wins:
   strip the duplicate build statement from the target-side file; the
   target file keeps the output as an ordinary dependency edge.

2) Shell commands: ninja on Windows CreateProcess-es the command line
   directly (no cmd.exe), so gyp's `cd <dir>; <cmd>` action commands fail
   with "CreateProcess failed: The system cannot find the file specified".
   (Empirically verified: even `&&` is not routed through cmd.) Rewrite to
   `cmd /c cd <dir> && <cmd>` so CreateProcess finds cmd.exe and cmd
   executes the cd+command pair.

Usage: fixup-ninja-dups.py <node-src-root> [--dry-run]
"""
import re
import sys
from pathlib import Path

BUILD_RE = re.compile(r'^build (.+?): (.*)$')
# matches both the raw gyp form (`cd <dir>; <cmd>`) and an earlier
# `&&` rewrite; both become `cmd /c cd <dir> && <cmd>` (idempotent: the
# rewritten form no longer starts with `cd`).
CD_SEMI_RE = re.compile(r'^(  command = )(cd [^;&]+?)(?:; |&& )')
CD_SEMI_SUB = r'\1cmd /c \2 && '
# Rules whose commands are POSIX shell one-liners. Ninja on Windows
# CreateProcess-es them directly and fails. Two treatments:
#   solink/solink_module: `if [ ... ]; then ...; fi` — cmd.exe cannot
#     parse POSIX test syntax, so run under sh -c "..." (Git for Windows
#     usr/bin must be on PATH; the expanded command contains no double
#     quotes, so wrapping is safe).
#   alink/alink_thin/copy: `rm -f x && ar ...` / `ln -f ... || (...)` —
#     cmd.exe parses &&, || and ( ); rm/ln/cp/touch resolve via PATH.
# cc/cxx/link/stamp are plain command lines and stay unwrapped.
SHELL_RULES = ('alink', 'alink_thin', 'solink', 'solink_module', 'copy')
SH_RULES = ('solink', 'solink_module')
RULE_CMD_RE = re.compile(r'^(  command = )(.+)$', re.MULTILINE)


def load_outputs(path: Path):
    """Return the set of declared build outputs of one .ninja file."""
    text = path.read_text(errors='replace')
    # join ninja line continuations: a line ending with ' $' continues on
    # the next line
    parts = []
    buf = ''
    for line in text.splitlines():
        line = line.rstrip()
        if buf:
            line = buf + line
            buf = ''
        if line.endswith('$'):
            buf = line[:-2]
            continue
        parts.append(line)
    if buf:
        parts.append(buf)
    outs = set()
    for line in parts:
        m = BUILD_RE.match(line)
        if m:
            outs.update(o.strip() for o in m.group(1).split())
    return outs


def main():
    root = Path(sys.argv[1]).resolve()
    dry = '--dry-run' in sys.argv
    outroot = root / 'out' / 'Release'
    host_outs = {}
    tgt_files = {}
    for f in sorted(outroot.rglob('*.ninja')):
        outs = load_outputs(f)
        if 'obj.host' in f.parts:
            for o in outs:
                host_outs.setdefault(o, []).append(f)
        else:
            tgt_files[f] = outs
    dup_files = {}
    for f, outs in tgt_files.items():
        dups = sorted(o for o in outs if o in host_outs)
        if dups:
            dup_files[f] = dups
    if dup_files:
        print(f'fixup-ninja-dups: {len(dup_files)} file(s) carry duplicate '
              f'build statements')
        for f, dups in dup_files.items():
            print(f'  {f.relative_to(root)}: {len(dups)} duplicate output(s)')
    else:
        print('fixup-ninja-dups: no duplicate build statements found')
    removed = 0
    shell_fixed = 0
    rules_wrapped = 0
    for f in sorted(outroot.rglob('*.ninja')):
        lines = f.read_text(errors='replace').splitlines()
        out = []
        i = 0
        current_rule = None
        while i < len(lines):
            line = lines[i]
            rm = re.match(r'^rule (\w+)$', line)
            if rm:
                current_rule = rm.group(1)
            cm = re.match(r'^  command = (.+)$', line)
            if (cm and current_rule in SHELL_RULES
                    and not cm.group(1).startswith(('cmd /c ', 'sh -c "'))):
                # collect the whole command: a line ending with ' $'
                # continues; the first line NOT ending with ' $' after a
                # continuation is the command tail
                j = i
                stmt = cm.group(1)
                while j + 1 < len(lines):
                    nxt = lines[j + 1].rstrip()
                    if nxt.endswith(' $'):
                        j += 1
                        stmt += ' ' + nxt[:-2].strip()
                    elif j > i and lines[j].rstrip().endswith(' $'):
                        j += 1
                        stmt += ' ' + nxt.strip()
                    else:
                        break
                if current_rule in SH_RULES:
                    wrapped = f'  command = sh -c "{stmt}"'
                else:
                    wrapped = f'  command = cmd /c {stmt}'
                out.append(wrapped)
                rules_wrapped += 1
                i = j + 1
                continue
            # a statement may span continuation lines (ending with ' $');
            # join them before matching, but remember the raw span
            j = i
            stmt = ''
            while j < len(lines):
                l = lines[j].rstrip()
                if stmt:
                    l = stmt + l
                if l.endswith('$'):
                    stmt = l[:-2]
                    j += 1
                    continue
                stmt = l
                j += 1
                break
            m = BUILD_RE.match(stmt) if stmt else None
            if m and f in dup_files and any(o in m.group(1).split()
                                            for o in dup_files[f]):
                removed += 1
                i = j  # drop the whole raw span
                continue
            newstmt, n = CD_SEMI_RE.subn(CD_SEMI_SUB, stmt)
            if n:
                shell_fixed += n
                # re-split the rewritten statement into raw lines
                out.extend(newstmt.split('\n'))
                i = j
                continue
            out.extend(lines[i:j])
            i = j
        if not dry:
            f.write_text('\n'.join(out) + '\n')
    print(f'fixup-ninja-dups: removed {removed} duplicate build statement(s), '
          f'rewrote {shell_fixed} cd-semicolon command(s), '
          f'wrapped {rules_wrapped} shell rule command(s)')
    return 0


if __name__ == '__main__':
    sys.exit(main())
