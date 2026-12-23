/* Isolated addon-load probe for T001-X64: after loading libc++_shared.so and
 * libnode.so (RTLD_NOW|RTLD_GLOBAL), dlopen the x86_64 hello-addon with
 * RTLD_NOW and report whether its undefined napi_* symbols bind to the
 * libnode.so exports in the global scope. Mirrors what node's
 * process.dlopen does, without node in the loop. */
#include <dlfcn.h>
#include <stdio.h>

int main(int argc, char **argv) {
    const char *dir = "/data/local/tmp/x64";
    void *cxx = dlopen("/data/local/tmp/x64/libc++_shared.so", RTLD_NOW | RTLD_GLOBAL);
    if (!cxx) { fprintf(stderr, "cxx failed: %s\n", dlerror()); return 2; }
    void *hn = dlopen("/data/local/tmp/x64/libnode.so", RTLD_NOW | RTLD_GLOBAL);
    if (!hn) { fprintf(stderr, "libnode failed: %s\n", dlerror()); return 2; }
    fprintf(stderr, "libnode loaded\n");
    const char *addon = argv[1];
    void *ha = dlopen(addon, RTLD_NOW);
    if (!ha) { fprintf(stderr, "ADDON_DLOPEN_FAILED: %s\n", dlerror()); return 1; }
    fprintf(stderr, "ADDON_DLOPEN_OK\n");
    void (*reg)(void) = (void (*)(void)) dlsym(ha, "napi_register_module_v1");
    fprintf(stderr, "napi_register_module_v1 at %p\n", (void *) reg);
    return 0;
}
