// t26 native: given the app's files dir (probes already extracted by Java),
// lay out the symlink engine -> engine-<sha16>, then dlopen each RUNPATH
// variant and report PASS/FAIL + dlerror() to logcat. Everything runs as the
// app uid in the app_data_file SELinux domain - the exact context D-3's
// layout lands in.
#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <stdio.h>
#include <string.h>
#include <errno.h>
#include <unistd.h>
#include <sys/stat.h>

#define LOG_TAG "T26"
#define LOGI(...) ((void)__android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__))
#define LOGE(...) ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))

static const char *kProbeNames[] = {
    "test_symlink.so", "test_symlink_slash.so", "test_direct.so",
    "test_missing.so", "test_origin.so",
};
static const int kProbeCount = (int)(sizeof(kProbeNames) / sizeof(kProbeNames[0]));

jint Java_com_dsh_t26_T26Native_run(JNIEnv *env, jclass clazz, jobject activity,
                                    jstring filesDirJ) {
    const char *filesDir = (*env)->GetStringUTFChars(env, filesDirJ, NULL);
    char shaDir[768], symlinkPath[768], fpath[768];
    snprintf(shaDir, sizeof(shaDir), "%s/engine-a1b2c3d4e5f6a7b8", filesDir);
    snprintf(symlinkPath, sizeof(symlinkPath), "%s/engine", filesDir);

    LOGI("files_dir=%s", filesDir);
    LOGI("sha_dir=%s", shaDir);
    LOGI("symlink=%s", symlinkPath);

    mkdir(shaDir, 0777);

    // candidate A: engine -> <sha16> (idempotent: clear a leftover symlink first)
    if (unlink(symlinkPath) == 0 || errno == ENOENT) {
        if (symlink("engine-a1b2c3d4e5f6a7b8", symlinkPath) == 0) {
            LOGI("symlink created: %s -> engine-a1b2c3d4e5f6a7b8", symlinkPath);
        } else {
            LOGE("symlink FAILED errno=%d(%s)", errno, strerror(errno));
        }
    } else {
        LOGE("unlink leftover FAILED errno=%d(%s)", errno, strerror(errno));
    }

    // dlopen matrix
    for (int i = 0; i < kProbeCount; i++) {
        snprintf(fpath, sizeof(fpath), "%s/%s", shaDir, kProbeNames[i]);
        void *h = dlopen(fpath, RTLD_NOW);
        if (!h) {
            LOGE("[%s] FAIL dlopen: %s", kProbeNames[i], dlerror());
            continue;
        }
        int (*fn)(void) = (int (*)(void))dlsym(h, "test_value");
        if (!fn) { LOGE("[%s] FAIL dlsym: %s", kProbeNames[i], dlerror()); dlclose(h); continue; }
        LOGI("[%s] PASS test_value=%d", kProbeNames[i], fn());
        dlclose(h);
    }
    (*env)->ReleaseStringUTFChars(env, filesDirJ, filesDir);
    return 0;
}
