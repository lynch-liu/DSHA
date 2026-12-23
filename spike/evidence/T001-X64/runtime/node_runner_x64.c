/*
 * Experiment-only x86_64 Android executable for the T001-X64 runtime probe.
 * Links the newly built x86_64 libnode.so, the probe-only liblogshim.so
 * (the T001 link defects are fixed separately in t9), and NDK libc++_shared.
 * Calls exported node::Start(int,char**) without modifying libnode.so.
 */
#include <stdio.h>

extern int node_start(int argc, char **argv) __asm__("_ZN4node5StartEiPPc");

int main(int argc, char **argv) {
  fprintf(stderr, "t001-x64-node-runner: entering node::Start argc=%d\n", argc);
  fflush(stderr);
  int rc = node_start(argc, argv);
  fprintf(stderr, "t001-x64-node-runner: node::Start returned rc=%d\n", rc);
  fflush(stderr);
  return rc;
}
