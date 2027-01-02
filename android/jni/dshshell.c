// dshshell JNI bridge — T103 in-process engine host (dlopen libnode + daemon thread node::Start).
//
// Why in-process: exec in the app_data_file SELinux domain is denied (t103 spike,
// execute_no_trans). Production load = dlopen libnode + run node::Start on a detached
// thread inside the app process (t103-INSTALL loadfree-check Go).
//
// Layout per ENGINE-CONTRACT / t27 embed:
//   libnode.so + libc++_shared.so  -> APK lib/<abi>/ (nativeLibraryDir, D-3 A)
//   engine payload                 -> assets/engine/engine.zip -> files/engine/<sha16>/ (Kotlin side)
//
// Channels handed to the engine:
//   DSH_BRIDGE_FD  = socketpair end kept by native; the Kotlin CapabilityHub holds the other end.
//   fd 2           = dup2 of the control pipe write end: newline-delimited android/* JSON
//                    notifications (android/host/listen ...) flow back to the Kotlin ControlChannel.
#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <unistd.h>
#include <pthread.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <errno.h>

#define LOG_TAG "DSHSHELL"
#define LOGI(...) ((void)__android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__))
#define LOGE(...) ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))

typedef int (*node_start_fn)(int argc, char **argv);

static int g_bridgeFd = -1;
static int g_ctrlWriteFd = -1;
static node_start_fn g_nodeStart = NULL;
static char g_dshHome[1024];
static char g_engineDir[1024];
static char g_nativeLibDir[1024];
static char g_dshHost[64] = "127.0.0.1";        // D-11 LAN: 回环默认，LAN 开启时改为所选 IP
static const char *g_dshTrustedHost = NULL;     // D-11 LAN: 非 NULL 时追加 --trusted-host
static int g_enginePort = 0;                     // 0 = OS-assigned; LAN 开启时固定 8787（设备侧按端口过滤，t1 验收遗留）

// Third-party plugins derive their writable home and temporary directories
// from these variables. Apply them before libnode loads, and again on the
// engine thread once DSH_HOME is available. Node's embedded os.tmpdir() still
// returns /tmp on Android; android/preload/android-env.cjs overrides it in JS
// before plugins load.
static void configure_plugin_runtime_env(const char *nativeLibDir, const char *dshHome) {
    char tmpDir[1100];
    snprintf(tmpDir, sizeof(tmpDir), "%s/tmp", dshHome);
    mkdir(tmpDir, 0700);
    setenv("HOME", dshHome, 1);
    setenv("TMPDIR", tmpDir, 1);
    setenv("TEMP", tmpDir, 1);
    setenv("TMP", tmpDir, 1);
    setenv("DSH_ANDROID_NATIVE_LIB_DIR", nativeLibDir, 1);
    // t43: @deepseek-ai/node-addon-system 的 flock（会话持久化排他锁）在 android
    // 走 DSH_NATIVE_DIR/libdsh_flock.so（.so 随 APK nativeLibraryDir 分发）。
    setenv("DSH_NATIVE_DIR", nativeLibDir, 1);

    // billion-context spawns its local proxy as a child Node process. The
    // in-process engine's execPath is not a CLI, so point it at the launcher
    // shipped beside libnode.so in the APK's executable nativeLibraryDir.
    char nodeRunner[1100];
    snprintf(nodeRunner, sizeof(nodeRunner), "%s/libbili_node.so", nativeLibDir);
    if (access(nodeRunner, X_OK) == 0) {
        setenv("BILLION_CONTEXT_NODE", nodeRunner, 1);
    } else {
        LOGE("billion-context Node runner unavailable: %s", nodeRunner);
    }
}

// Runs in a detached thread: setenv DSH_BRIDGE_FD + DSH_HOME, chdir into the engine
// payload root, then node::Start with the dsh-mobile argv set (script =
// <engineDir>/bin/dsh.mjs, --expose-internals required by cordis-plugin-loader's
// requireInternal, profile dsh-mobile, host 127.0.0.1, port 0 -> OS-assigned,
// --no-open: the shell never opens a browser; WebView loads the signed entry
// URL reported on the control channel). S-2-EMU 07-real-engine-boot 口径。
static void *engine_thread(void *arg) {
    (void)arg;
    if (chdir(g_engineDir) != 0) LOGE("chdir(%s) failed: %s", g_engineDir, strerror(errno));
    char fdStr[32];
    snprintf(fdStr, sizeof(fdStr), "%d", g_bridgeFd);
    setenv("DSH_BRIDGE_FD", fdStr, 1);
    setenv("DSH_HOME", g_dshHome, 1);

    // t29：Node os.tmpdir() 在无 TMPDIR/TEMP/TMP 时回落到 /tmp（安卓不存在）→
    // dsh-spill-local 的 mkdtemp 直接 ENOENT（"2 entries did not activate"）。
    // 指向 app 私有目录并预建。
    configure_plugin_runtime_env(g_nativeLibDir, g_dshHome);

    // argv 布局（10 或 12 项）：dsh --expose-internals <script> --profile dsh-mobile
    // --host <host> --port 0 --no-open [--trusted-host <host>]
    // D-11 局域网访问：host 由壳传入（"127.0.0.1" 或所选局域网 IP）；
    // LAN 开启时追加 --trusted-host <host>（host-only 形式；若 dsh 要求 host:port
    // 则真机验收时调整——当前先按 host-only 实现）。
    char argvBuf[12][1024];
    char *argv[12];
    int argc = 10;
    snprintf(argvBuf[0], sizeof(argvBuf[0]), "dsh");
    // t29 根因：--expose-internals 必须在脚本路径之前——Node 只解析脚本前的选项为
    // 自身 flag（进 process.execArgv）；放脚本后会被当脚本参数，dsh-app-boot 的
    // internalModules 守卫（requireBuiltin('internal/modules/esm/loader')）因
    // execArgv 缺失直接报 "requires --expose-internals"。
    snprintf(argvBuf[1], sizeof(argvBuf[1]), "--expose-internals");
    snprintf(argvBuf[2], sizeof(argvBuf[2]), "%s/bin/dsh.mjs", g_engineDir);
    // t29 根因：dsh CLI（commander）遇到第一个未知选项后不再解析后续选项
    // （--profile 在前、其余 app 参数按 CLI 口径透传）。
    snprintf(argvBuf[3], sizeof(argvBuf[3]), "--profile");
    snprintf(argvBuf[4], sizeof(argvBuf[4]), "dsh-mobile");
    snprintf(argvBuf[5], sizeof(argvBuf[5]), "--host");
    snprintf(argvBuf[6], sizeof(argvBuf[6]), "%s", g_dshHost);
    snprintf(argvBuf[7], sizeof(argvBuf[7]), "--port");
    snprintf(argvBuf[8], sizeof(argvBuf[8]), "%d", g_enginePort);
    snprintf(argvBuf[9], sizeof(argvBuf[9]), "--no-open");
    if (g_dshTrustedHost != NULL) {
        snprintf(argvBuf[10], sizeof(argvBuf[10]), "--trusted-host");
        snprintf(argvBuf[11], sizeof(argvBuf[11]), "%s", g_dshTrustedHost);
        argc = 12;
    }
    for (int i = 0; i < argc; i++) argv[i] = argvBuf[i];

    // node::Start never returns while the engine lives (SDK stdin owns the loop).
    int rc = g_nodeStart(argc, argv);
    LOGE("node::Start returned rc=%d (engine exited)", rc);
    return NULL;
}

// Java_com_dsh_shell_EngineNative_startEngine(JNIEnv *env, jclass clazz,
//     jstring nativeLibDirJ, jstring engineDirJ, jstring dshHomeJ,
//     jint bridgeFd, jint ctrlWriteFd, jstring hostJ, jstring trustedHostJ)
//
// bridgeFd/ctrlWriteFd are already-created fds owned by the caller (Kotlin side):
// the socketpair ends and the pipe write end. Both stay open here; the thread
// inherits them. engineDir/dshHome are copied into process-lifetime statics
// before the detached thread starts (GetStringUTFChars buffers die with the call).
// host = webserver bind address ("127.0.0.1" or a chosen LAN IP, D-11);
// trustedHost = non-null only when LAN access is on (appended as --trusted-host).
// Returns 0 on success, -1 with a logcat reason on failure.
JNIEXPORT jint JNICALL
Java_com_dsh_shell_EngineNative_startEngine(JNIEnv *env, jclass clazz,
                                            jstring nativeLibDirJ, jstring engineDirJ,
                                            jstring dshHomeJ,
                                            jint bridgeFd, jint ctrlWriteFd,
                                            jstring hostJ, jstring trustedHostJ,
                                            jint enginePortJ) {
    const char *nativeLibDir = (*env)->GetStringUTFChars(env, nativeLibDirJ, NULL);
    const char *engineDir = (*env)->GetStringUTFChars(env, engineDirJ, NULL);
    const char *dshHome = (*env)->GetStringUTFChars(env, dshHomeJ, NULL);
    const char *host = (hostJ != NULL)
        ? (*env)->GetStringUTFChars(env, hostJ, NULL) : g_dshHost;
    const char *trustedHost = (trustedHostJ != NULL)
        ? (*env)->GetStringUTFChars(env, trustedHostJ, NULL) : NULL;
    g_enginePort = enginePortJ;

    char libnodePath[1024], libcxxPath[1024];
    snprintf(libnodePath, sizeof(libnodePath), "%s/libnode.so", nativeLibDir);
    snprintf(libcxxPath, sizeof(libcxxPath), "%s/libc++_shared.so", nativeLibDir);
    configure_plugin_runtime_env(nativeLibDir, dshHome);

    // libc++_shared must be RTLD_GLOBAL before libnode: libnode's DT_NEEDED sees the
    // already-loaded global copy (t103 loadfree-check: RTLD_LOCAL leaves its symbols
    // out of the global pool -> undefined __android_log_print etc.).
    void *libcxx = dlopen(libcxxPath, RTLD_NOW | RTLD_GLOBAL);
    if (!libcxx) { LOGE("preload libc++_shared FAILED: %s", dlerror()); goto fail; }
    void *libnode = dlopen(libnodePath, RTLD_NOW | RTLD_GLOBAL);
    if (!libnode) { LOGE("dlopen libnode FAILED: %s", dlerror()); goto fail; }
    g_nodeStart = (node_start_fn)dlsym(libnode, "_ZN4node5StartEiPPc");
    if (!g_nodeStart) { LOGE("dlsym node::Start FAILED: %s", dlerror()); goto fail; }

    g_bridgeFd = bridgeFd;
    snprintf(g_engineDir, sizeof(g_engineDir), "%s", engineDir);
    snprintf(g_dshHome, sizeof(g_dshHome), "%s", dshHome);
    snprintf(g_nativeLibDir, sizeof(g_nativeLibDir), "%s", nativeLibDir);
    if (host != NULL) snprintf(g_dshHost, sizeof(g_dshHost), "%s", host);
    if (trustedHost != NULL) g_dshTrustedHost = trustedHost;   // 指向 GetStringUTFChars 缓冲（线程启动前有效）
    // 控制 write 端同步 dup2 到 fd 2/1（线程启动前完成，Java 侧无需保留引用）。
    // 注意：fd 由 Kotlin 的 ParcelFileDescriptor 拥有——native 侧绝不 close()
    // （fdsan 会 abort：attempted to close fd owned by ParcelFileDescriptor）。
    if (ctrlWriteFd >= 0) {
        if (dup2(ctrlWriteFd, STDOUT_FILENO) < 0) LOGE("dup2(stdout) failed: %s", strerror(errno));
        if (dup2(ctrlWriteFd, STDERR_FILENO) < 0) LOGE("dup2(stderr) failed: %s", strerror(errno));
    }

    pthread_t tid;
    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
    if (pthread_create(&tid, &attr, engine_thread, NULL) != 0) {
        LOGE("pthread_create FAILED"); goto fail;
    }
    pthread_attr_destroy(&attr);

    LOGI("engine started: libnode=%s engineDir=%s dshHome=%s bridgeFd=%d host=%s trusted=%s",
         libnodePath, engineDir, dshHome, bridgeFd,
         (hostJ != NULL ? host : "n/a"), (trustedHostJ != NULL ? trustedHost : "off"));
    (*env)->ReleaseStringUTFChars(env, nativeLibDirJ, nativeLibDir);
    (*env)->ReleaseStringUTFChars(env, engineDirJ, engineDir);
    (*env)->ReleaseStringUTFChars(env, dshHomeJ, dshHome);
    if (hostJ != NULL) (*env)->ReleaseStringUTFChars(env, hostJ, host);
    if (trustedHostJ != NULL) (*env)->ReleaseStringUTFChars(env, trustedHostJ, trustedHost);
    return 0;

fail:
    (*env)->ReleaseStringUTFChars(env, nativeLibDirJ, nativeLibDir);
    (*env)->ReleaseStringUTFChars(env, engineDirJ, engineDir);
    (*env)->ReleaseStringUTFChars(env, dshHomeJ, dshHome);
    if (hostJ != NULL) (*env)->ReleaseStringUTFChars(env, hostJ, host);
    if (trustedHostJ != NULL) (*env)->ReleaseStringUTFChars(env, trustedHostJ, trustedHost);
    return -1;
}
