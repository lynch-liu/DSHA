// S-2-EMU native probes (t15). Compiled for arm64-v8a with the NDK (API 26),
// loaded by System.loadLibrary("s2emu") inside the app process.
//
// Every probe appends one JSON object to the returned string. The Java side
// logs the whole string under the S2EMU tag, so logcat alone is evidence.
//
// Probe map (answers the R4 residual question):
//   P1 dlopen(libnode.so path, RTLD_NOW|RTLD_GLOBAL)  -> fail-fast relocation check
//   P2 dlsym(RTLD_DEFAULT "__android_log_print") + call it -> libnode's own
//      liblog relocation resolved in the app namespace (the shell-domain defect)
//   P3 dlopen(linked addon, RTLD_NOW) + dlsym napi_register_module_v1
//   P4 dlopen(std addon, RTLD_NOW)                  -> contrast case
//   P5 node::Start(script)                          -> real Node + addon in-process
#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <stdio.h>
#include <string.h>

#define TAG "S2EMU"

static void log_line(const char *fmt, ...) {
    char buf[512];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(buf, sizeof(buf), fmt, ap);
    va_end(ap);
    __android_log_print(ANDROID_LOG_INFO, TAG, "%s", buf);
}

// Trivial JSON builder: we only ever embed short strings we control.
typedef struct { char b[8192]; size_t n; } jbuf;
static void jb(jbuf *j, const char *s) {
    size_t cap = sizeof(j->b) - j->n;
    size_t len = strlen(s);
    if (len > cap) len = cap;
    memcpy(j->b + j->n, s, len);
    j->n += len;
    j->b[j->n] = 0;
}
static void jadd_kv(jbuf *j, const char *key, const char *val) {
    char pair[256];
    snprintf(pair, sizeof(pair), "\"%s\":", key);
    jb(j, pair);
    jb(j, val);
}

static void probe_dlopen(jbuf *j, const char *label, const char *path, int flags) {
    char pair[512];
    snprintf(pair, sizeof(pair), "\"%s\":", label);
    jb(j, pair);
    void *h = dlopen(path, flags);
    if (h) {
        jb(j, "{\"handle\":\"ok\"}");
        dlclose(h);
    } else {
        const char *err = dlerror();
        char esc[512];
        snprintf(esc, sizeof(esc), "{\"error\":\"%s\"}", err ? err : "(null)");
        jb(j, esc);
        log_line("PROBE %s dlopen FAILED: %s", label, err ? err : "(null)");
    }
}

static void probe_symcall(jbuf *j) {
    jb(j, "\"P2_log_print\":");
    void *sym = dlsym(RTLD_DEFAULT, "__android_log_print");
    if (!sym) {
        jb(j, "{\"sym\":false}");
        return;
    }
    int (*fn)(int, const char *, const char *, ...) =
        (int (*)(int, const char *, const char *, ...)) sym;
    int rc = fn(ANDROID_LOG_INFO, TAG, "s2emu-relocation-ok");
    char v[128];
    snprintf(v, sizeof(v), "{\"sym\":true,\"call_rc\":%d}", rc);
    jb(j, v);
    log_line("PROBE P2 __android_log_print call rc=%d", rc);
}

static void probe_addon_sym(jbuf *j, const char *label, const char *path) {
    char pair[256];
    snprintf(pair, sizeof(pair), "\"%s\":", label);
    jb(j, pair);
    void *h = dlopen(path, RTLD_NOW);
    if (!h) {
        const char *err = dlerror();
        char esc[512];
        snprintf(esc, sizeof(esc), "{\"dlopen_error\":\"%s\"}", err ? err : "(null)");
        jb(j, esc);
        log_line("PROBE %s dlopen FAILED: %s", label, err ? err : "(null)");
        return;
    }
    void *reg = dlsym(h, "napi_register_module_v1");
    char v[128];
    snprintf(v, sizeof(v), "{\"dlopen\":\"ok\",\"napi_register_module_v1\":%s}",
             reg ? "true" : "false");
    jb(j, v);
    log_line("PROBE %s dlopen OK, napi_register_module_v1=%s", label, reg ? "true" : "false");
    dlclose(h);
}

JNIEXPORT jstring JNICALL
Java_com_dsh_s2emu_MainActivity_nativeRunProbes(JNIEnv *env, jobject thiz,
                                                jstring libnodePath,
                                                jstring addonLinkedPath,
                                                jstring addonStdPath,
                                                jstring scriptPath) {
    jbuf j;
    j.n = 0;
    j.b[0] = 0;
    jb(&j, "{");

    const char *lnp = (*env)->GetStringUTFChars(env, libnodePath, NULL);
    const char *alp = (*env)->GetStringUTFChars(env, addonLinkedPath, NULL);
    const char *asp = (*env)->GetStringUTFChars(env, addonStdPath, NULL);
    const char *scp = (*env)->GetStringUTFChars(env, scriptPath, NULL);

    // P1: dlopen libnode by full path, fail-fast.
    {
        char pair[128];
        snprintf(pair, sizeof(pair), "\"P1_libnode\":");
        jb(&j, pair);
        void *h = dlopen(lnp, RTLD_NOW | RTLD_GLOBAL);
        if (h) {
            jb(&j, "{\"dlopen\":\"ok\"}");
            log_line("PROBE P1 libnode dlopen OK (app namespace satisfied relocations)");
        } else {
            const char *err = dlerror();
            char esc[512];
            snprintf(esc, sizeof(esc), "{\"dlopen_error\":\"%s\"}", err ? err : "(null)");
            jb(&j, esc);
            log_line("PROBE P1 libnode dlopen FAILED: %s", err ? err : "(null)");
        }
        if (h) dlclose(h);
    }

    probe_symcall(&j);
    probe_addon_sym(&j, "P3_addon_linked", alp);
    probe_addon_sym(&j, "P4_addon_std", asp);

    // P5: run real Node in-process; script writes its own result file.
    jb(&j, "\"P5_node_start\":");
    {
        void *nodeLib = dlopen(lnp, RTLD_NOW | RTLD_GLOBAL);
        if (!nodeLib) {
            jb(&j, "{\"libnode_reopen_failed\":true}");
        } else {
            void *sym = dlsym(nodeLib, "_ZN4node5StartEiPPc");
            if (!sym) {
                jb(&j, "{\"node_start_symbol\":false}");
                log_line("PROBE P5 node::Start symbol not found");
            } else {
                int (*nodeStart)(int, char **) = (int (*)(int, char **)) sym;
                char *argv[] = { (char *) "node", (char *) scp, NULL };
                log_line("PROBE P5 node::Start launching script %s", scp);
                int rc = nodeStart(2, argv);
                char v[64];
                snprintf(v, sizeof(v), "{\"rc\":%d}", rc);
                jb(&j, v);
                log_line("PROBE P5 node::Start returned rc=%d", rc);
            }
            dlclose(nodeLib);
        }
    }

    jb(&j, "}");
    (*env)->ReleaseStringUTFChars(env, libnodePath, lnp);
    (*env)->ReleaseStringUTFChars(env, addonLinkedPath, alp);
    (*env)->ReleaseStringUTFChars(env, addonStdPath, asp);
    (*env)->ReleaseStringUTFChars(env, scriptPath, scp);
    return (*env)->NewStringUTF(env, j.b);
}
