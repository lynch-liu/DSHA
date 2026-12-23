// libt103log.so — symbol-forwarding shim (prototype workaround).
//
// Root cause chain (measured on emulator, app process, API 35):
//   t10-built libnode.so has NO DT_NEEDED liblog.so (t9/t15 builds had it),
//   so its undefined __android_log_print must come from the GLOBAL scope.
//   But liblog.so is already mapped in the app process with LOCAL scope
//   (pulled in as a DT_NEEDED of libt103inst.so loaded by System.loadLibrary),
//   and dlopen() of an already-loaded library does not re-scope it.
//   => no global __android_log_print => libnode RTLD_NOW fails with
//      "cannot locate symbol \"__android_log_print\"".
//
// This shim depends on liblog.so (DT_NEEDED) so its own calls resolve
// locally, and it EXPORTS __android_log_print itself. Loaded with
// RTLD_GLOBAL it lands that symbol in the global scope where libnode
// finds it. Production fix is engine build linking -llog again.
#include <android/log.h>
#include <stdarg.h>
#include <stdio.h>

int __android_log_print(int prio, const char *tag, const char *fmt, ...) {
    char buf[1024];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    return __android_log_write(prio, tag, buf);
}
