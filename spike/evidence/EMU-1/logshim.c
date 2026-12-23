/*
 * liblog ABI shim for the ndk_translation path (EMU-1 / S-2 probe).
 *
 * Why: engine/prebuilts/arm64-v8a/libnode.so has ONE undefined symbol
 * `__android_log_print` (unversioned) but no DT_NEEDED liblog.so. On the
 * x86_64 Android 35 emulator image the translated
 * /system/lib64/arm64/liblog.so DOES export it, but as a *default-versioned*
 * symbol `__android_log_print@@LIBLOG`; under ndk_translation the dlopen of
 * libnode.so still fails with
 *   "cannot locate symbol \"__android_log_print\" referenced by .../libnode.so"
 * even after liblog.so is preloaded with RTLD_GLOBAL (measured 2026-12-23).
 * On a real arm64 device bionic binds unversioned refs to default versions,
 * so this is expected to be an emulator/translation-only quirk.
 *
 * This shim provides the plain unversioned symbol so the load can proceed.
 * Build: aarch64-linux-android21-clang -shared -fPIC -O0 -o liblogshim.so logshim.c
 * Use:   PROBE_PRELOAD=/data/local/tmp/liblogshim.so:/data/local/tmp/libc++_shared.so \
 *        /data/local/tmp/arm64probe /data/local/tmp/libnode.so napi_get_version
 */
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>

static const char *prio_name(int prio) {
    switch (prio) {
        case 2: return "V";
        case 3: return "D";
        case 4: return "I";
        case 5: return "W";
        case 6: return "E";
        case 7: return "F";
        default: return "?";
    }
}

int __android_log_print(int prio, const char *tag, const char *fmt, ...) {
    va_list ap;
    fprintf(stderr, "[%s/%s] ", prio_name(prio), tag ? tag : "node");
    va_start(ap, fmt);
    vfprintf(stderr, fmt, ap);
    va_end(ap);
    fputc('\n', stderr);
    return 1;
}

int __android_log_vprint(int prio, const char *tag, const char *fmt, va_list ap) {
    fprintf(stderr, "[%s/%s] ", prio_name(prio), tag ? tag : "node");
    int n = vfprintf(stderr, fmt, ap);
    fputc('\n', stderr);
    return n;
}

int __android_log_write(int prio, const char *tag, const char *msg) {
    return fprintf(stderr, "[%s/%s] %s\n", prio_name(prio), tag ? tag : "node",
                   msg ? msg : "");
}

void __android_log_assert(const char *cond, const char *tag, const char *fmt, ...) {
    fprintf(stderr, "[F/%s] assert failed: %s\n", tag ? tag : "node",
            cond ? cond : "?");
    if (fmt) {
        va_list ap;
        va_start(ap, fmt);
        vfprintf(stderr, fmt, ap);
        va_end(ap);
        fputc('\n', stderr);
    }
    abort();
}
