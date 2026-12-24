# t63 experiment: dlopen libnode with RTLD_LAZY so the undefined
# __android_log_print (bound to the arm64 system liblog under translation)
# does not eagerly abort the load; cross-arch calls go through the
# translation layer at call time.
import re, sys

p = r'C:\LOCAL\DSHA\repo\spike\tools\t103-split\native\engine-bridge.c'
t = open(p, 'rb').read().decode('utf-8', errors='surrogateescape')

old = '    void *hn = dlopen(path, RTLD_NOW);'
new = ('    /* t63b: RTLD_LAZY - the undefined __android_log_print eagerly\n'
       '     * fails the RTLD_NOW load because the namespace\'s liblog.so\n'
       '     * entry is the arm64 system lib under translation; lazy binding\n'
       '     * lets the load succeed and cross-arch calls go through the\n'
       '     * translation layer at call time. */\n'
       '    void *hn = dlopen(path, RTLD_LAZY);')
if old not in t:
    print('MISS'); sys.exit(1)
t = t.replace(old, new, 1)
open(p, 'wb').write(t.encode('utf-8', errors='surrogateescape'))
print('patched RTLD_LAZY')
