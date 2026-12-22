#!/usr/bin/env python3
"""T001 build-tree patch: V8 host toolset source selection for win host.

Upstream v8.gyp (Node v24.22.3 tree) selects base/platform sources for the
v8_libbase target assuming an android cross-compile host of linux or macOS:

  - features.gypi defines is_posix as NOT(win) AND NOT(fuchsia) evaluated for
    the TARGET os (android) -> is_posix=1, so the is_posix branch adds
    platform-posix.* to BOTH toolsets;
  - the is_android branch adds platform-posix.* unconditionally and picks
    platform-linux.cc for the host toolset.

On a Windows build host both selections are wrong for the HOST toolset:
MinGW has no sys/mman.h (platform-posix.cc fails) and the winnt.h ->
x86intrin.h chain declares __builtin_ia32_* macros that shadow V8's
constexpr RotateRight32 (bits.h) — a hard error, not a warning.

This script patches the build tree's tools/v8_gypfiles/v8.gyp so that:

  - the is_posix branch only applies to the target toolset, or to a host
    whose host_os is not win;
  - the is_android branch keeps posix sources for the target toolset and
    for linux/mac hosts, and selects the win32 platform sources
    (platform-win32.cc + stack_trace_win.cc + _CRT_RAND_S) for a win host.

The target toolset output is unchanged (still android: posix + linux.cc).
Idempotent: re-running on an already patched file is a no-op.

Usage: patch-v8gyp-host.py <node-src-root>
"""
import io
import sys

PATCHES = [
    # (anchor, replacement) — anchors must be unique in the file
    (
        """        ['is_posix or is_fuchsia', {
          'sources': [
            '<(V8_ROOT)/src/base/platform/platform-posix.cc',
            '<(V8_ROOT)/src/base/platform/platform-posix.h',
          ],
          'conditions': [
            ['OS != "aix" and OS != "os400" and OS != "solaris"', {
              'sources': [
                '<(V8_ROOT)/src/base/platform/platform-posix-time.cc',
                '<(V8_ROOT)/src/base/platform/platform-posix-time.h',
              ],
            }],
          ],
        }],""",
        """        ['is_posix or is_fuchsia', {
          'target_conditions': [
            # T001: host toolset on a win host must not compile posix
            # platform files (upstream assumes linux/mac host for android).
            ['_toolset=="target" or host_os!="win"', {
              'sources': [
                '<(V8_ROOT)/src/base/platform/platform-posix.cc',
                '<(V8_ROOT)/src/base/platform/platform-posix.h',
              ],
              'conditions': [
                ['OS != "aix" and OS != "os400" and OS != "solaris"', {
                  'sources': [
                    '<(V8_ROOT)/src/base/platform/platform-posix-time.cc',
                    '<(V8_ROOT)/src/base/platform/platform-posix-time.h',
                  ],
                }],
              ],
            }],
          ],
        }],""",
    ),
    (
        """        ['is_android', {
          'sources': [
            '<(V8_ROOT)/src/base/platform/platform-posix.cc',
            '<(V8_ROOT)/src/base/platform/platform-posix.h',
            '<(V8_ROOT)/src/base/platform/platform-posix-time.cc',
            '<(V8_ROOT)/src/base/platform/platform-posix-time.h',
          ],
          'link_settings': {
            'target_conditions': [
              ['_toolset=="host" and host_os=="linux"', {
                'libraries': [
                  '-ldl'
                ],
              }],
            ],
          },
          'target_conditions': [
            ['_toolset=="host"', {
              'sources': [
                '<(V8_ROOT)/src/base/debug/stack_trace_posix.cc',
                '<(V8_ROOT)/src/base/platform/platform-linux.cc',
              ],
            }, {
              'sources': [
                '<(V8_ROOT)/src/base/debug/stack_trace_android.cc',
                '<(V8_ROOT)/src/base/platform/platform-linux.cc',
              ],
            }],
          ],
        }],""",
        """        ['is_android', {
          'link_settings': {
            'target_conditions': [
              ['_toolset=="host" and host_os=="linux"', {
                'libraries': [
                  '-ldl'
                ],
              }],
            ],
          },
          'target_conditions': [
            ['_toolset=="target" or (_toolset=="host" and (host_os=="linux" or host_os=="mac"))', {
              'sources': [
                '<(V8_ROOT)/src/base/platform/platform-posix.cc',
                '<(V8_ROOT)/src/base/platform/platform-posix.h',
                '<(V8_ROOT)/src/base/platform/platform-posix-time.cc',
                '<(V8_ROOT)/src/base/platform/platform-posix-time.h',
              ],
              'conditions': [
                ['_toolset=="target"', {
                  'sources': [
                    '<(V8_ROOT)/src/base/debug/stack_trace_android.cc',
                    '<(V8_ROOT)/src/base/platform/platform-linux.cc',
                  ],
                }],
              ],
            }, {
              # T001: win host toolset for android target -> win32 platform.
              'sources': [
                '<(V8_ROOT)/src/base/debug/stack_trace_win.cc',
                '<(V8_ROOT)/src/base/platform/platform-win32.cc',
                '<(V8_ROOT)/src/base/platform/platform-win32.h',
                '<(V8_ROOT)/src/base/win32-headers.h',
              ],
              'defines': ['_CRT_RAND_S'],
            }],
          ],
        }],""",
    ),
    (
        """            ['OS=="win"', {
              'sources': [
                '<(V8_ROOT)/src/diagnostics/unwinding-info-win64.cc',
              ],
            }],""",
        """            ['OS=="win" or (_toolset=="host" and host_os=="win")', {
              'sources': [
                '<(V8_ROOT)/src/diagnostics/unwinding-info-win64.cc',
              ],
            }],
            # T001: Windows host tools building an arm64 target use the V8
            # arm64 simulator.  The simulator/trap-handler references above
            # are emitted unconditionally, so select the Windows handlers and
            # simulator probe-memory implementation for the host toolset even
            # though the target OS is android.
            ['(_toolset=="host" and host_os=="win") and v8_enable_webassembly==1', {
              'sources': [
                '<(V8_ROOT)/src/trap-handler/handler-inside-win.cc',
                '<(V8_ROOT)/src/trap-handler/handler-outside-win.cc',
                '<(V8_ROOT)/src/trap-handler/handler-outside-simulator.cc',
              ],
            }],""",
    ),
]


def main():
    root = sys.argv[1].rstrip('/\\')
    path = root + '/tools/v8_gypfiles/v8.gyp'
    src = io.open(path, encoding='utf-8').read()
    for i, (old, new) in enumerate(PATCHES, 1):
        # idempotence: skip if this patch is already applied
        if new.split('\n')[1] in src and new in src:
            print('patch %d already applied' % i)
            continue
        if src.count(old) != 1:
            print('patch %d: anchor not found (count=%d) — v8.gyp layout '
                  'changed; refusing to guess' % (i, src.count(old)))
            return 1
        src = src.replace(old, new)
        print('patch %d applied' % i)
    io.open(path, 'w', encoding='utf-8', newline='').write(src)
    print('v8.gyp patched: host toolset win32 source selection for android target')
    return 0


if __name__ == '__main__':
    sys.exit(main())
