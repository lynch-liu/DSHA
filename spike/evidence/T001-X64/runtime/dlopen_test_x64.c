/* Load-only probe: dlopen x86_64 libnode.so + libc++_shared.so, dlsym node::Start,
 * print addresses, then exit WITHOUT calling node::Start. Isolates load-time
 * (relocation/static-initializer) failures from node::Start runtime failures. */
#include <dlfcn.h>
#include <stdio.h>

int main(void) {
  void *hpp = dlopen("/data/local/tmp/x64/libc++_shared.so", RTLD_NOW | RTLD_GLOBAL);
  if (!hpp) { fprintf(stderr, "dlopen libc++_shared failed: %s\n", dlerror()); return 1; }
  fprintf(stderr, "libc++_shared.so loaded at %p\n", hpp);
  void *hn = dlopen("/data/local/tmp/x64/libnode.so", RTLD_NOW | RTLD_GLOBAL);
  if (!hn) { fprintf(stderr, "dlopen libnode failed: %s\n", dlerror()); return 1; }
  fprintf(stderr, "libnode.so loaded at %p\n", hn);
  void *s = dlsym(hn, "_ZN4node5StartEiPPc");
  if (!s) { fprintf(stderr, "dlsym node::Start failed: %s\n", dlerror()); return 1; }
  fprintf(stderr, "node::Start at %p\n", s);
  fprintf(stderr, "LOAD_ONLY_OK\n");
  return 0;
}
