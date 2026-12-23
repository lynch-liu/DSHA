// t103 native: current pointer write (tmp+fsync+rename), symlink repoint,
// GC (N=1), dlopen verification of the installed tree, boot adjudication,
// and deterministic SIGKILL injection points for half-state testing.
#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <stdio.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <signal.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <dirent.h>
#include <fcntl.h>
#include <stdlib.h>

#define LOG_TAG "T103"
#define LOGI(...) ((void)__android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__))
#define LOGE(...) ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))

static int is_hex16(const char *s) {
    if (strlen(s) != 16) return 0;
    for (const char *p = s; *p; p++)
        if (!((*p >= '0' && *p <= '9') || (*p >= 'a' && *p <= 'f'))) return 0;
    return 1;
}

// atomic current write: tmp + fsync + rename over the pointer file
static int write_current(const char *filesDir, const char *sha) {
    char curPath[512], tmpPath[560];
    snprintf(curPath, sizeof(curPath), "%s/engine-current", filesDir);
    snprintf(tmpPath, sizeof(tmpPath), "%s/engine-current.tmp", filesDir);
    int fd = open(tmpPath, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) { LOGE("open tmp failed errno=%d", errno); return -1; }
    char buf[32];
    int len = snprintf(buf, sizeof(buf), "%s\n", sha);
    if (write(fd, buf, len) != len) { LOGE("write failed"); close(fd); return -1; }
    if (fsync(fd) != 0) { LOGE("fsync failed errno=%d", errno); close(fd); return -1; }
    close(fd);
    if (rename(tmpPath, curPath) != 0) { LOGE("rename failed errno=%d", errno); return -1; }
    // fsync the directory so the rename itself is durable
    int dfd = open(filesDir, O_RDONLY | O_DIRECTORY);
    if (dfd >= 0) { fsync(dfd); close(dfd); }
    return 0;
}

static int read_current(const char *filesDir, char *out, size_t n) {
    char path[512];
    snprintf(path, sizeof(path), "%s/engine-current", filesDir);
    FILE *f = fopen(path, "r");
    if (!f) return -1;
    if (!fgets(out, n, f)) { fclose(f); return -1; }
    fclose(f);
    out[strcspn(out, "\r\n")] = 0;
    {   // DEBUG: always dump what was read
        char hex[128];
        int m = 0;
        for (size_t i = 0; i < strlen(out) && m < 120; i++)
            m += snprintf(hex + m, sizeof(hex) - m, "%02x", (unsigned char)out[i]);
        LOGI("read_current DEBUG: len=%zu raw=[%s] path=%s", strlen(out), hex, path);
        if (!is_hex16(out)) {
            LOGE("read_current: buffer not 16-hex, len=%zu raw=[%s] path=%s",
                 strlen(out), hex, path);
            return -2;
        }
    }
    return 0;
}

// repoint files/engine -> engine-<sha> (tmp symlink + rename = atomic replace)
static int repoint_symlink(const char *filesDir, const char *sha) {
    char linkPath[512], tmpLink[560], target[512];
    snprintf(linkPath, sizeof(linkPath), "%s/engine", filesDir);
    snprintf(tmpLink, sizeof(tmpLink), "%s/engine.tmp-link", filesDir);
    snprintf(target, sizeof(target), "engine-%s", sha);
    unlink(tmpLink);
    if (symlink(target, tmpLink) != 0) { LOGE("symlink tmp failed errno=%d", errno); return -1; }
    if (rename(tmpLink, linkPath) != 0) { LOGE("rename link failed errno=%d", errno); return -1; }
    return 0;
}

static int verify_dlopen(const char *filesDir) {
    char path[768];
    // preload libc++_shared.so explicitly: libnode.so has no RUNPATH
    // covering the app-private dir. liblog.so is NOT preloaded: the app
    // process already carries liblog via the framework, and dlopening the
    // system copy drags libc++.so into the app namespace (measured failure:
    // "library \"libc++.so\" not found: needed by .../liblog.so in namespace clns-7").
    snprintf(path, sizeof(path), "%s/engine/libc++_shared.so", filesDir);
    // RTLD_GLOBAL is required: with the default RTLD_LOCAL the preloaded
    // library lands in a local scope and libnode.so's DT_NEEDED resolution
    // cannot see it (measured: "library \"libc++_shared.so\" not found").
    void *h0 = dlopen(path, RTLD_GLOBAL | RTLD_NOW);
    // The t10-built libnode.so lacks DT_NEEDED liblog.so (t9's build had it),
    // so __android_log_print is not resolvable by DT_NEEDED in the app
    // namespace. liblog.so is already mapped but in LOCAL scope (pulled in
    // by libt103inst's DT_NEEDED), and dlopen() does not re-scope an
    // already-loaded library — hence the forwarding shim libt103log.so
    // (RTLD_GLOBAL puts its exported symbol in the global scope).
    // Production fix belongs on the engine build side (link -llog).
    void *hs = dlopen("libt103log.so", RTLD_GLOBAL | RTLD_NOW);
    if (!hs) {
        LOGE("PRELOAD t103log FAIL: %s", dlerror());
    } else {
        void *sym = dlsym(RTLD_DEFAULT, "__android_log_print");
        void *symSelf = dlsym(hs, "__android_log_print");
        LOGI("PRELOAD t103log ok=%p dlsym(default)=%p dlsym(self)=%p", hs, sym, symSelf);
    }
    if (!h0) {
        LOGE("VERIFY FAIL: preload dlopen(%s): %s", path, dlerror());
        return -1;
    }
    // no dlclose: the preload must stay resident (production semantics)
    // dlopen through the pointer symlink: files/engine/libnode.so
    snprintf(path, sizeof(path), "%s/engine/libnode.so", filesDir);
    void *h = dlopen(path, RTLD_NOW);
    if (!h) {
        LOGE("VERIFY FAIL: dlopen(%s): %s", path, dlerror());
        // diagnostic: does RTLD_LAZY bind where RTLD_NOW cannot?
        void *hl = dlopen(path, RTLD_LAZY | RTLD_GLOBAL);
        if (hl) {
            LOGI("DIAG: RTLD_LAZY dlopen OK -> binding lookup misses global scope");
            dlclose(hl);
        } else {
            LOGE("DIAG: RTLD_LAZY also fails: %s", dlerror());
        }
        return -1;
    }
    LOGI("VERIFY PASS: resolved=%s", path);
    dlclose(h);
    return 0;
}

// GC: keep current + (previous, if listed); drop other engine-* dirs
static void gc_versions(const char *filesDir, const char *keepSha, const char *prevSha) {
    char dirPath[512], keep0[512], keep1[512];
    snprintf(dirPath, sizeof(dirPath), "%s/engine", filesDir);
    DIR *d = opendir(dirPath);
    if (!d) return;
    snprintf(keep0, sizeof(keep0), "engine-%s", keepSha);
    snprintf(keep1, sizeof(keep1), "engine-%s", prevSha ? prevSha : "");
    struct dirent *e;
    while ((e = readdir(d)) != NULL) {
        if (strncmp(e->d_name, "engine-", 7) != 0) continue;
        if (strcmp(e->d_name, keep0) == 0) continue;
        if (prevSha && strcmp(e->d_name, keep1) == 0) continue;
        char p[768];
        snprintf(p, sizeof(p), "%s/engine/%s", filesDir, e->d_name);
        // best-effort recursive delete
        char cmd[900];
        snprintf(cmd, sizeof(cmd), "rm -rf '%s' 2>/dev/null", p);
        if (system(cmd) != 0) LOGE("gc: rm failed for %s", p);
        else LOGI("GC: dropped %s", e->d_name);
    }
    closedir(d);
}

static void hard_kill() {
    LOGI("hard_kill: raising SIGKILL");
    raise(SIGKILL);
}

// install finish: write current -> repoint symlink -> GC -> verify
JNIEXPORT void JNICALL
Java_com_dsh_t103_T103Native_finishInstall(JNIEnv *env, jclass clazz, jstring filesDirJ,
                                           jstring shaJ, jstring killpointJ) {
    (void)env; (void)clazz;
    const char *filesDir = (*env)->GetStringUTFChars(env, filesDirJ, NULL);
    const char *sha = (*env)->GetStringUTFChars(env, shaJ, NULL);
    const char *killpoint = killpointJ ? (*env)->GetStringUTFChars(env, killpointJ, NULL) : NULL;

    if (killpoint && strcmp(killpoint, "before_current") == 0) {
        LOGI("KILLPOINT before_current reached -> SIGKILL (current not yet written)");
        hard_kill();
    }
    char prevSha[32] = {0};
    if (read_current(filesDir, prevSha, sizeof(prevSha)) == 0) {
        LOGI("finishInstall: previous version=%s", prevSha);
    }
    if (write_current(filesDir, sha) != 0) { LOGE("finishInstall: write_current failed"); return; }
    LOGI("finishInstall: current written -> %s", sha);
    if (killpoint && strcmp(killpoint, "after_current") == 0) {
        LOGI("KILLPOINT after_current reached -> SIGKILL (current written, symlink not yet)");
        hard_kill();
    }
    if (repoint_symlink(filesDir, sha) != 0) { LOGE("finishInstall: symlink failed"); return; }
    // GC keeps current + previous (N=1) for rollback, drops stale engine-* dirs
    gc_versions(filesDir, sha, prevSha[0] ? prevSha : NULL);
    // libnode.so is pushed into the version dir after install (it rides APK lib/
    // in production); verify at boot instead - see README ﾧ6
    LOGI("finishInstall: DONE sha=%s (verify deferred to boot: libnode not yet staged)", sha);
}

// boot adjudication: read current -> validate -> heal symlink -> verify; half-state rules
JNIEXPORT void JNICALL
Java_com_dsh_t103_T103Native_bootAdjudicate(JNIEnv *env, jclass clazz, jstring filesDirJ) {
    (void)clazz;
    const char *filesDir = (*env)->GetStringUTFChars(env, filesDirJ, NULL);
    char sha[32];
    int rc = read_current(filesDir, sha, sizeof(sha));
    if (rc == -1) {
        LOGE("BOOT: engine-current missing - prototype has no assets fallback: DETERMINISTIC FAILURE (first boot must come from APK assets)");
        return;
    }
    if (rc == -2) {
        LOGE("BOOT: engine-current invalid (not 16-hex): DETERMINISTIC FAILURE");
        return;
    }
    char dirPath[512];
    snprintf(dirPath, sizeof(dirPath), "%s/engine-%s", filesDir, sha);
    struct stat st;
    if (stat(dirPath, &st) != 0 || !S_ISDIR(st.st_mode)) {
        LOGE("BOOT: current sha=%s -> engine dir missing: DETERMINISTIC FAILURE (assets fallback not implemented in prototype)", sha);
        return;
    }
    LOGI("BOOT: current=%s dir exists", sha);
    // heal symlink if drifted
    char linkPath[512], target[256];
    snprintf(linkPath, sizeof(linkPath), "%s/engine", filesDir);
    ssize_t n = readlink(linkPath, target, sizeof(target) - 1);
    if (n < 0) {
        if (repoint_symlink(filesDir, sha) == 0) LOGI("BOOT: symlink healed (was missing) -> engine-%s", sha);
        else LOGE("BOOT: symlink heal failed errno=%d", errno);
    } else {
        target[n] = 0;
        char want[64];
        snprintf(want, sizeof(want), "engine-%s", sha);
        if (strcmp(target, want) != 0) {
            LOGI("BOOT: symlink drift (->%s), healing -> engine-%s", target, sha);
            repoint_symlink(filesDir, sha);
        } else {
            LOGI("BOOT: symlink consistent -> engine-%s", target);
        }
    }
    if (verify_dlopen(filesDir) != 0) LOGE("BOOT: verify failed");
    else LOGI("BOOT: VERIFY PASS sha=%s", sha);
}

// switch/rollback: repoint current + symlink to an already-installed version dir
JNIEXPORT void JNICALL
Java_com_dsh_t103_T103Native_switchVersion(JNIEnv *env, jclass clazz, jstring filesDirJ,
                                           jstring shaJ) {
    (void)clazz;
    const char *filesDir = (*env)->GetStringUTFChars(env, filesDirJ, NULL);
    const char *sha = (*env)->GetStringUTFChars(env, shaJ, NULL);
    char dirPath[512];
    snprintf(dirPath, sizeof(dirPath), "%s/engine-%s", filesDir, sha);
    struct stat st;
    if (stat(dirPath, &st) != 0 || !S_ISDIR(st.st_mode)) {
        LOGE("SWITCH: target engine-%s missing - nothing to switch to", sha);
        return;
    }
    char prevSha[32] = {0};
    if (read_current(filesDir, prevSha, sizeof(prevSha)) != 0) prevSha[0] = 0;
    if (write_current(filesDir, sha) != 0) { LOGE("SWITCH: write_current failed"); return; }
    if (repoint_symlink(filesDir, sha) != 0) { LOGE("SWITCH: symlink failed"); return; }
    gc_versions(filesDir, sha, prevSha[0] ? prevSha : NULL);
    LOGI("SWITCH: current+symlink -> %s (prev=%s)", sha, prevSha);
    if (verify_dlopen(filesDir) != 0) LOGE("SWITCH: verify failed");
    else LOGI("SWITCH: VERIFY PASS sha=%s", sha);
}

JNIEXPORT void JNICALL
Java_com_dsh_t103_T103Native_hardKill(JNIEnv *env, jclass clazz) {
    (void)env; (void)clazz;
    hard_kill();
}
