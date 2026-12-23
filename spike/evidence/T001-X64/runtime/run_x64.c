/*
 * T001-X64 runtime probe runner (x86_64 native on emulator-5554).
 *
 * Same proven pattern as EMU-1's arm64run.c, but for the x86_64 guest:
 * dlopen libc++_shared.so + libnode.so (RTLD_NOW|GLOBAL), resolve
 * node::Start(int,char**) (mangled _ZN4node5StartEiPPc) and call it with
 * the probe JS as argv[1].
 *
 * __android_log_print is exported by this executable itself (-rdynamic +
 * logshim.c): libnode.so references it unversioned and the emulator's
 * liblog.so only exports the default-versioned symbol, so dlopen of
 * libnode.so fails with
 *   "cannot locate symbol \"__android_log_print\" referenced by .../libnode.so"
 * without an executable-level definition (measured 2026-12-23 on
 * emulator-5554, x86_64 Android 15 guest; LD_PRELOAD of the shim .so also
 * satisfied the load, mirroring EMU-1's ndk_translation finding).
 *
 * Note: a directly-linked runner (DT_NEEDED libnode.so) segfaults silently
 * on this emulator before main; the dlopen route is used instead. The
 * direct-link defect is tracked for t9.
 *
 * Build (NDK r30, host Windows):
 *   x86_64-linux-android21-clang -O0 -w -rdynamic -o run_x64 run_x64.c logshim.c -ldl
 * Run:
 *   PROBE_DIR=/data/local/tmp/x64 /data/local/tmp/x64/run_x64 check-addon.js <addon-path>
 */
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef int (*start_fn)(int, char **);

int main(int argc, char **argv) {
    const char *dir = getenv("PROBE_DIR") ? getenv("PROBE_DIR") : "/data/local/tmp/x64";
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
