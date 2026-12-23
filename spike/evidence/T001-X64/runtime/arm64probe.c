/*
 * EMU-1 / S-2 probe: does this x86_64 emulator's ARM64 translation layer
 * (ro.dalvik.vm.native.bridge = libndk_translation.so,
 *  ro.enable.native.bridge.exec = 1) actually let us dlopen the
 * arm64-v8a libnode.so produced by T001 (engine/prebuilts/arm64-v8a/)?
 *
 * Build (host: Windows, NDK r30):
 *   aarch64-linux-android21-clang -O0 -o arm64probe arm64probe.c -ldl
 * Run on device:
 *   adb push arm64probe /data/local/tmp/ && adb push libnode.so /data/local/tmp/
 *   adb shell /data/local/tmp/arm64probe /data/local/tmp/libnode.so
 *   # satisfy libnode.so's DT_NEEDED "libc++_shared.so" inside the translated
 *   # default namespace by loading it by absolute path first (env PROBE_PRELOAD):
 *   adb shell PROBE_PRELOAD=/data/local/tmp/libc++_shared.so \
 *       /data/local/tmp/arm64probe /data/local/tmp/libnode.so napi_get_version
 *
 * Exit codes: 0 = dlopen+dlsym OK, 1 = usage, 2 = dlopen failed, 3 = dlsym failed.
 * This program deliberately does NOT call into node: it only proves that arm64
 * machine code executes and that an arm64 shared object can be loaded by the
 * bionic dynamic linker under translation. Node startup is S-2 proper.
 */
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

int main(int argc, char **argv) {
    if (argc < 2) {
        fprintf(stderr, "usage: %s <path-to-arm64-libnode.so> [symbol]\n", argv[0]);
        return 1;
    }
    const char *lib = argv[1];
    const char *sym = (argc > 2) ? argv[2] : "napi_get_version";

    printf("probe: machine=aarch64 built=%s %s\n", __DATE__, __TIME__);
    fflush(stdout);

    /* Preload dependencies by absolute path. The x86_64 image's /system is erofs
     * (read-only, remount needs an unlocked bootloader), so libc++_shared.so cannot
     * be installed into /system/lib64/arm64; and LD_PRELOAD is useless because
     * arm64 exec goes through the x86_64 runner
     * /system/bin/ndk_translation_program_runner_binfmt_misc_arm64, which refuses
     * an EM_AARCH64 preload. Loading the soname here registers it in the same
     * (default) linker namespace, so libnode.so's DT_NEEDED resolves from it. */
    const char *pre = getenv("PROBE_PRELOAD");
    if (pre && *pre) {
        const char *s;
        const char *p = pre;
        while ((s = strchr(p, ':')) != NULL || (p && *p)) {
            char name[512];
            size_t n = s ? (size_t)(s - p) : strlen(p);
            if (n >= sizeof(name)) n = sizeof(name) - 1;
            memcpy(name, p, n);
            name[n] = '\0';
            void *h = dlopen(name, RTLD_NOW | RTLD_GLOBAL);
            if (h) printf("preload OK: %s\n", name);
            else fprintf(stderr, "preload FAILED: %s -> %s\n", name, dlerror());
            fflush(stdout);
            if (!s) break;
            p = s + 1;
        }
    }

    void *h = dlopen(lib, RTLD_NOW | RTLD_GLOBAL);
    if (!h) {
        fprintf(stderr, "dlopen FAILED: %s\n", dlerror());
        return 2;
    }
    printf("dlopen OK: %s\n", lib);
    fflush(stdout);

    void *p = dlsym(h, sym);
    if (!p) {
        fprintf(stderr, "dlsym(%s) FAILED: %s\n", sym, dlerror());
        return 3;
    }
    printf("dlsym OK: %s -> %p\n", sym, p);

    if (strcmp(sym, "napi_get_version") == 0) {
        int (*v)(void) = (int (*)(void)) p;
        printf("napi_get_version() = %d\n", v());
    }
    dlclose(h);
    return 0;
}
