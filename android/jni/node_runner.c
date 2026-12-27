/*
 * Executable entry point for plugin-owned Node child processes.
 *
 * The APK already ships libnode.so for the in-process engine. Linking this
 * launcher into the APK's native library directory gives that same runtime a
 * second, executable entry point without executing files extracted from
 * app_data_file.
 */
#include <stdio.h>

extern int node_start(int argc, char **argv) __asm__("_ZN4node5StartEiPPc");

// Bionic rejects ARM64 executables whose TLS segment is aligned below 64.
// libnode carries a large TLS alignment; keep the launcher's own TLS segment
// at the same alignment even though this entry point has no thread-local data.
__thread char node_runner_tls_anchor __attribute__((used, aligned(64)));

int main(int argc, char **argv) {
    return node_start(argc, argv);
}
