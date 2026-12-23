/*
 * In-process Node host bridge (experiment-only, s1-apk-form).
 *
 * The app SELinux domain (untrusted_app) is denied execute_no_trans on
 * app_data_file, so no engine binary can be exec'd from the app's private
 * dir. Instead libnode is dlopen'd through this .so's DT_NEEDED (jniLibs)
 * and node::Start runs on a dedicated Java thread, inside the app process.
 *
 * Env contract mirrors repo/scripts/node-runner.sh: DSH_RUNNER_* point at
 * the extracted engine root; cwd becomes the engine root.
 */
#include <jni.h>
#include <dlfcn.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <fcntl.h>

extern int node_start(int argc, char **argv) __asm__("_ZN4node5StartEiPPc");

#ifndef NODE_ABI
#define NODE_ABI arm64-v8a
#endif
/* NODE_ABI arrives bare (shell quoting is unreliable here); stringify it. */
#define NODE_ABI_STR(x) #x
#define NODE_ABI_ NODE_ABI_STR(NODE_ABI)

JNIEXPORT jint JNICALL
Java_com_dsh_s1apk_EngineBridge_startNode(JNIEnv *env, jclass cls, jstring engineRootJ,
                                         jstring homeJ, jobjectArray argvJ) {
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

    // S-2 P5 parity: promote the DT_NEEDED-loaded libnode to global scope
    // before node::Start (the working s2emu probe used RTLD_GLOBAL on its
    // dlopen; link-time DT_NEEDED alone leaves the app-local namespace).
    dlopen("libnode.so", RTLD_NOLOAD | RTLD_GLOBAL);

    fprintf(stderr, "BRIDGE: entering node_start argc=%d argv0=%s argv1=%s\n",
            (int)(n + 2), argv[0], argv[1]);
    fflush(stderr);
    int rc = node_start((int)(n + 2), argv);

    for (jsize i = 0; i < n; i++) free(argv[i + 2]);
    free(argv);
    (*env)->ReleaseStringUTFChars(env, engineRootJ, engineRoot);
    return (jint)rc;
}
