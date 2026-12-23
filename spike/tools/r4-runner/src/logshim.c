/*
 * Experiment-only compatibility shim for the simulator probe.
 *
 * The published arm64-v8a libnode.so references __android_log_print but
 * does not declare liblog.so in DT_NEEDED. Preloading the system liblog
 * (or even an absolute path to it) from the arm64 process did not resolve
 * the symbol. This tiny arm64 DSO provides the missing symbol so that the
 * probe can find out whether anything else prevents libnode from loading.
 *
 * Messages are forwarded to stderr; this shim is NOT part of any proposed
 * shipping payload.
 */
#include <stdarg.h>
#include <stdio.h>

int __android_log_print(int prio, const char *tag, const char *fmt, ...) {
  char msg[2048];
  va_list ap;
  va_start(ap, fmt);
  int n = vsnprintf(msg, sizeof(msg), fmt, ap);
  va_end(ap);
  fprintf(stderr, "[logshim prio=%d tag=%s] %s\n", prio, tag ? tag : "", msg);
  return n;
}

int __android_log_vprint(int prio, const char *tag, const char *fmt, va_list ap) {
  char msg[2048];
  int n = vsnprintf(msg, sizeof(msg), fmt, ap);
  fprintf(stderr, "[logshim prio=%d tag=%s] %s\n", prio, tag ? tag : "", msg);
  return n;
}
