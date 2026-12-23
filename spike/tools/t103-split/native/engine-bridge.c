/*
 * In-process Node host bridge (experiment-only, t103-split).
 *
 * The app SELinux domain (untrusted_app) is denied execute_no_trans on
 * app_data_file, so no engine binary can be exec'd from the app's private
 * dir. node::Start therefore runs in-process on a dedicated Java thread.
 *
 * t63 load-path fix: this .so no longer DT_NEEDEDs libnode.so. With
 * extractNativeLibs=false the linker maps libnode's segments straight out
 * of base.apk (r--s mmap), and t53's crash matrix closed that combination
 * down: x86_64 ndk_translation x APK-mmap libnode = FORTIFY
 * "pthread_mutex_lock called on a destroyed mutex" abort ~0.5 s after the
 * engine thread starts (arm64-native and extractNativeLibs=true / files
 * dlopen paths never crash — s1-apk-form @70d7728 full engine on the
 * emulator, t30/t50 install flows). So the Java side extracts
 * lib/<abi>/{libnode.so,libc++_shared.so} out of the APK zip into
 * files/engine/native/<abi>/ and ensureLibnode() dlopens them from that
 * file mapping instead.
 *
 * Env contract mirrors repo/scripts/node-runner.sh: DSH_RUNNER_* point at
 * the extracted engine root; cwd becomes the engine root.
 */
#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdarg.h>

#ifndef NODE_ABI
#define NODE_ABI arm64-v8a
#endif
/* NODE_ABI arrives bare (shell quoting is unreliable here); stringify it. */
#define NODE_ABI_STR(x) #x
#define NODE_ABI_ NODE_ABI_STR(NODE_ABI)

#define LOG_TAG "S1BRIDGE"
#define LOGI(...) ((void)__android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__))
#define LOGE(...) ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))

/* node::Start resolved at runtime from the dlopen'd libnode (t63):
 * no link-time DT_NEEDED means no APK-mmap of libnode at bridge load. */
typedef int (*node_start_fn)(int argc, char **argv);
static node_start_fn g_node_start = NULL;

/* t63 diag helper: logcat is unreliable for this bridge (logshim redefines
 * __android_log_print and forwards to stderr, which this process drops),
 * so traces go to /data/local/tmp/bridge-diag.txt (readable via adb shell
 * without run-as). */
static void diag_log(const char *fmt, ...) {
    va_list ap;
    FILE *df = fopen("/data/local/tmp/bridge-diag.txt", "a");
    if (!df) return;
    va_start(ap, fmt);
    vfprintf(df, fmt, ap);
    va_end(ap);
    fclose(df);
}

/* Stage the APK-bundled native libs as files and load libnode from the
 * file mapping (t53-safe path). Must run before startNode. */
JNIEXPORT jint JNICALL
Java_com_dsh_s1apk_EngineBridge_ensureLibnode(JNIEnv *env, jclass cls,
                                              jstring filesDirJ, jstring abiJ) {
    (void)cls;
    const char *filesDir = (*env)->GetStringUTFChars(env, filesDirJ, NULL);
    const char *abi = (*env)->GetStringUTFChars(env, abiJ, NULL);
    diag_log("ENTER filesDir=%s abi=%s\n", filesDir, abi);
    if (filesDir == NULL || abi == NULL) return -1;
    char dir[4096];
    char path[4352];
    snprintf(dir, sizeof dir, "%s/engine/native/%s", filesDir, abi);
    /* libc++_shared first, RTLD_GLOBAL: libnode.so carries no RUNPATH
     * covering the app-private dir, so its DT_NEEDED libc++_shared.so
     * only resolves against the global scope (t30 verify_dlopen lesson). */
    snprintf(path, sizeof path, "%s/libc++_shared.so", dir);
    void *hc = dlopen(path, RTLD_GLOBAL | RTLD_NOW);
    diag_log("dlopen c++ rc=%p err=%s\n", (void *)hc, hc ? "(ok)" : dlerror());
    if (!hc) {
        LOGE("ENSURE FAIL: dlopen(%s): %s", path, dlerror());
        return -1;
    }
    snprintf(path, sizeof path, "%s/libnode.so", dir);
    void *hn = dlopen(path, RTLD_NOW);
    diag_log("dlopen node rc=%p err=%s\n", (void *)hn, hn ? "(ok)" : dlerror());
    if (!hn) {
        LOGE("ENSURE FAIL: dlopen(%s): %s", path, dlerror());
        return -1;
    }
    g_node_start = (node_start_fn)dlsym(hn, "_ZN4node5StartEiPPc");
    diag_log("dlsym node_start=%p\n", (void *)g_node_start);
    if (g_node_start == NULL) {
        LOGE("ENSURE FAIL: dlsym(_ZN4node5StartEiPPc): %s", dlerror());
        return -1;
    }
    LOGI("ENSURE ok: libnode mapped from file %s", dir);
    return 0;
}

JNIEXPORT jint JNICALL
Java_com_dsh_s1apk_EngineBridge_startNode(JNIEnv *env, jclass cls, jstring engineRootJ,
                                         jstring homeJ, jobjectArray argvJ) {
    (void)cls;
    if (g_node_start == NULL) {
        LOGE("startNode called before ensureLibnode");
        return -1;
    }
    const char *engineRoot = (*env)->GetStringUTFChars(env, engineRootJ, NULL);
    if (engineRoot == NULL) return -1;
    const char *home = (*env)->GetStringUTFChars(env, homeJ, NULL);
    if (home == NULL) return -1;

    setenv("DSH_RUNNER_ENGINE_ROOT", engineRoot, 1);
    setenv("DSH_RUNNER_NODE_PREBUILT_ABI", NODE_ABI_, 1);
    char modules[4096];
    char prebuilts[4096];
    char logshim[4096];
    snprintf(modules, sizeof modules, "%s/node_modules", engineRoot);
    snprintf(prebuilts, sizeof prebuilts, "%s/prebuilts/" NODE_ABI_, engineRoot);
    snprintf(logshim, sizeof logshim, "%s/runtime/" NODE_ABI_, engineRoot);
    setenv("DSH_RUNNER_NODE_MODULES_PATH", modules, 1);
    setenv("DSH_RUNNER_NODE_PREBUILT_PATH", prebuilts, 1);
    setenv("DSH_RUNNER_LOG_SHIM_PATH", logshim, 1);
    setenv("DSH_HOME", home, 1);
    chdir(engineRoot);

    // Redirect C-level stdout/stderr into the engine log the Java side polls:
    // System.setOut only rewrites Java's PrintStream, not the fd node writes
    // through, so without this dup2 node's own output is invisible.
    {
        char logPath[4096];
        snprintf(logPath, sizeof logPath, "%s/engine.log", engineRoot);
        int fd = open(logPath, O_WRONLY | O_CREAT | O_APPEND, 0644);
        if (fd >= 0) {
            dup2(fd, STDOUT_FILENO);
            dup2(fd, STDERR_FILENO);
            close(fd);
        }
    }

    jsize n = (*env)->GetArrayLength(env, argvJ);
    /* node::Start's argv convention: argv[0] is the executable name, argv[1]
     * the script, the rest the app args. Java passes [script, ...args];
     * prepend the synthetic executable slot so process.argv.slice(2) in the
     * dsh CLI sees exactly ["--profile", ...]. The host preparation also
     * requires internal modules (internal/modules/esm/loader), which plain
     * require() only resolves with --expose-internals in execArgv — desktop
     * reaches the same state through the native addon; the Android shim
     * needs the flag, so it rides in argv right after the executable slot. */
    char **argv = (char **)malloc(sizeof(char *) * (size_t)(n + 2));
    if (argv == NULL) return -1;
    argv[0] = "node";
    argv[1] = "--expose-internals";
    for (jsize i = 0; i < n; i++) {
        jstring js = (jstring)(*env)->GetObjectArrayElement(env, argvJ, i);
        const char *cs = (*env)->GetStringUTFChars(env, js, NULL);
        argv[i + 2] = cs ? strdup(cs) : NULL;
        (*env)->ReleaseStringUTFChars(env, js, cs);
    }

    fprintf(stderr, "BRIDGE: entering node_start argc=%d argv0=%s argv1=%s\n",
            (int)(n + 2), argv[0], argv[1]);
    fflush(stderr);
    int rc = g_node_start((int)(n + 2), argv);

    for (jsize i = 0; i < n; i++) free(argv[i + 2]);
    free(argv);
    (*env)->ReleaseStringUTFChars(env, engineRootJ, engineRoot);
    return (jint)rc;
}
