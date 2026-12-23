/*
 * S-2-on-emulator decisive probe: start the engine for real.
 *
 * Loads T001's arm64-v8a libnode.so inside an arm64 process running on the
 * x86_64 Android 35 emulator via ndk_translation, resolves node::Start(int, char**)
 * (mangled _ZN4node5StartEiPPc, exported at 0x3c2829c per llvm-readelf) and calls it.
 *
 * __android_log_print is provided by logshim.c linked in with -rdynamic: without an
 * exported definition the dlopen of libnode.so fails with
 *   "cannot locate symbol \"__android_log_print\" referenced by .../libnode.so"
 * even though /system/lib64/arm64/liblog.so exports __android_log_print@@LIBLOG
 * (measured 2026-12-23; preloading liblog.so or liblogshim.so via dlopen+RTLD_GLOBAL
 * did NOT satisfy it, only the executable-level export did).
 *
 * Build (NDK r30, host Windows):
 *   aarch64-linux-android21-clang -O0 -w -rdynamic -o arm64run arm64run.c logshim.c -ldl
 * Run:
 *   adb push arm64run libc++_shared.so libnode.so /data/local/tmp/
 *   adb shell /data/local/tmp/arm64run -p process.versions.node
 *   adb shell /data/local/tmp/arm64run -e "console.log(require('os').cpus().length)"
 * Exit code = node's exit code (127/2/3 = probe failure paths).
 */
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef int (*start_fn)(int, char **);

int main(int argc, char **argv) {
    const char *dir = getenv("PROBE_DIR") ? getenv("PROBE_DIR") : "/data/local/tmp";
    char libcxx[512], libnode[512];
    snprintf(libcxx, sizeof(libcxx), "%s/libc++_shared.so", dir);
    snprintf(libnode, sizeof(libnode), "%s/libnode.so", dir);

    void *cxx = dlopen(libcxx, RTLD_NOW | RTLD_GLOBAL);
    if (!cxx) {
        fprintf(stderr, "preload FAILED: %s -> %s\n", libcxx, dlerror());
        return 2;
    }
    printf("preload OK: %s\n", libcxx);

    void *h = dlopen(libnode, RTLD_NOW | RTLD_GLOBAL);
    if (!h) {
        fprintf(stderr, "dlopen FAILED: %s -> %s\n", libnode, dlerror());
        return 2;
    }
    printf("dlopen OK: %s\n", libnode);
    fflush(stdout);

    start_fn start = (start_fn) dlsym(h, "_ZN4node5StartEiPPc");
    if (!start) {
        fprintf(stderr, "dlsym node::Start FAILED: %s\n", dlerror());
        return 3;
    }
    printf("dlsym node::Start -> %p\n", (void *) start);
    fflush(stdout);

    char *nargv[32];
    int n = 0;
    nargv[n++] = (char *) "node";
    for (int i = 1; i < argc && n < 30; i++) nargv[n++] = argv[i];
    nargv[n] = NULL;

    printf("---- calling node::Start(argc=%d) ----\n", n);
    fflush(stdout);
    int rc = start(n, nargv);
    printf("---- node::Start returned %d ----\n", rc);
    fflush(stdout);
    return rc == 255 ? 3 : rc;
}
