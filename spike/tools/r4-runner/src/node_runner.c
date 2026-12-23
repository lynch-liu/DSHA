/*
 * Experiment-only arm64 executable. It links the unmodified T001 libnode.so
 * as a dependency together with the experiment-only liblogshim.so (which
 * supplies __android_log_print that libnode.so imports but does not list in
 * DT_NEEDED) and NDK r30's libc++_shared.so, then calls the exported
 * node::Start(int,char**) entry (Itanium C++ mangling _ZN4node5StartEiPPc).
 */
#include <stdio.h>

extern int node_start(int argc, char **argv) __asm__("_ZN4node5StartEiPPc");

int main(int argc, char **argv) {
  fprintf(stderr, "node-runner: entering node::Start argc=%d\n", argc);
  fflush(stderr);
  int rc = node_start(argc, argv);
  fprintf(stderr, "node-runner: node::Start returned rc=%d\n", rc);
  fflush(stderr);
  return rc;
}
