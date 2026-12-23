/*
 * t30-device dlopen_runner: production-semantics Node entry for the REAL
 * device (arm64, no translation layer). dlopens libnode.so by path
 * (RTLD_NOW), resolves node::Start via dlsym, and calls it with argv —
 * mirroring the APK production form (dlopen, no direct linking).
 *
 * Env knobs (all optional):
 *   DLOPEN_NOShim=1   skip the libc++/liblog preloads entirely (pure
 *                     DT_NEEDED resolution test)
 *   DLOPEN_PRELOAD    extra .so to dlopen RTLD_GLOBAL|RTLD_NOW first
 *                     (path form; repeatable via ':' separator)
 *
 * Build: clang --target=aarch64-linux-android26 -O2 -g0 -fPIE -pie
 *        -o dlopen_runner dlopen_runner.c -ldl -llog -lm
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <dlfcn.h>

typedef int (*node_start_fn)(int argc, char **argv);

int main(int argc, char **argv) {
    const char *libnode = getenv("DLOPEN_LIBNODE");
    if (!libnode) libnode = "libnode.so";
    const char *noship = getenv("DLOPEN_NOSHIM");

    if (!noship || strcmp(noship, "1") != 0) {
        /* production preload chain: libc++_shared RTLD_GLOBAL (libnode has
         * no RUNPATH over the app-private dir) then any extras */
        const char *pre = getenv("DLOPEN_PRELOAD");
        if (pre && *pre) {
            char buf[1024];
            strncpy(buf, pre, sizeof(buf) - 1);
            buf[sizeof(buf) - 1] = 0;
            char *save = NULL;
            for (char *tok = strtok_r(buf, ":", &save); tok; tok = strtok_r(NULL, ":", &save)) {
                void *h = dlopen(tok, RTLD_GLOBAL | RTLD_NOW);
                if (!h) {
                    fprintf(stderr, "PRELOAD FAIL %s: %s\n", tok, dlerror());
                    return 3;
                }
                fprintf(stderr, "preloaded %s -> %p\n", tok, h);
            }
        }
        /* libc++_shared must be preloaded RTLD_GLOBAL (measured on emulator:
         * RTLD_LOCAL leaves it invisible to libnode's DT_NEEDED) */
        const char *cpp = getenv("DLOPEN_LIBCPP");
        if (cpp && *cpp) {
            void *h = dlopen(cpp, RTLD_GLOBAL | RTLD_NOW);
            if (!h) {
                fprintf(stderr, "LIBCPP PRELOAD FAIL %s: %s\n", cpp, dlerror());
                return 3;
            }
            fprintf(stderr, "preloaded %s -> %p\n", cpp, h);
        }
    } else {
        fprintf(stderr, "noshim mode: no preloads, pure DT_NEEDED resolution\n");
    }

    void *h = dlopen(libnode, RTLD_NOW);
    if (!h) {
        fprintf(stderr, "DLOPEN FAIL %s: %s\n", libnode, dlerror());
        return 2;
    }
    fprintf(stderr, "dlopened %s -> %p\n", libnode, h);

    node_start_fn start = (node_start_fn)dlsym(h, "_ZN4node5StartEiPPc");
    if (!start) {
        fprintf(stderr, "DSYM FAIL _ZN4node5StartEiPPc: %s\n", dlerror());
        return 4;
    }
    fprintf(stderr, "node::Start resolved -> %p, calling with argc=%d\n", (void *)start, argc);
    fflush(stderr);
    int rc = start(argc, argv);
    fprintf(stderr, "node::Start returned rc=%d\n", rc);
    fflush(stderr);
    return rc;
}
