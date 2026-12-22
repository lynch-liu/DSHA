/* aarch64-linux-android{API}-clang(.exe) shim — Windows-native replacement for
 * the NDK's bash wrapper script (CreateProcess cannot run extension-less
 * bash scripts). Prepends --target=aarch64-linux-android{API} to the clang
 * invocation, exactly like the wrapper does. argv[0] decides clang vs clang++.
 * -cc1 invocations pass --target through untouched (wrapper behavior).
 *
 * Build (MinGW gcc, from this directory):
 *   gcc -O2 -DSHIM_CLANG=\"clang.exe\" -o aarch64-linux-android26-clang.exe shim.c
 *   gcc -O2 -DSHIM_CLANG=\"clang++.exe\" -o aarch64-linux-android26-clang++.exe shim.c
 *
 * Env overrides: SHIM_CLANG_REAL / SHIM_CLANGXX_REAL point at the real
 * clang.exe / clang++.exe (defaults to the sibling .exe next to this file).
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <windows.h>

#ifndef SHIM_CLANG
#define SHIM_CLANG "clang.exe"
#endif
#ifndef SHIM_TARGET
#define SHIM_TARGET "aarch64-linux-android26"
#endif

/* Quote one argv element using the MSVC/CommandLineToArgvW rules.  In
 * particular, gyp emits options such as -DOPENSSLDIR="/etc/ssl"; simply
 * wrapping argv[i] in more quotes would strip those embedded quotes before
 * clang expands the macro. */
static int append_quoted(char *out, int n, int cap, const char *arg) {
  if (n + 1 >= cap) return -1;
  out[n++] = '"';
  for (const char *p = arg;; p++) {
    size_t slashes = 0;
    while (*p == '\\') { p++; slashes++; }
    if (*p == '"') {
      for (size_t i = 0; i < 2 * slashes + 1; i++) {
        if (n + 1 >= cap) return -1;
        out[n++] = '\\';
      }
      if (n + 1 >= cap) return -1;
      out[n++] = '"';
    } else if (*p == '\0') {
      for (size_t i = 0; i < 2 * slashes; i++) {
        if (n + 1 >= cap) return -1;
        out[n++] = '\\';
      }
      break;
    } else {
      for (size_t i = 0; i < slashes; i++) {
        if (n + 1 >= cap) return -1;
        out[n++] = '\\';
      }
      if (n + 1 >= cap) return -1;
      out[n++] = *p;
    }
  }
  if (n + 1 >= cap) return -1;
  out[n++] = '"';
  out[n] = '\0';
  return n;
}

int main(int argc, char **argv) {
  int is_cxx = (argc > 0 && argv[0] && strstr(argv[0], "clang++") != NULL);
  const char *real = getenv(is_cxx ? "SHIM_CLANGXX_REAL" : "SHIM_CLANG_REAL");
  char realpath[MAX_PATH];
  if (!real || !*real) {
    char exe[MAX_PATH], *slash;
    GetModuleFileNameA(NULL, exe, sizeof(exe));
    slash = strrchr(exe, '\\');
    if (slash) strcpy(slash + 1, SHIM_CLANG); else strcpy(exe, SHIM_CLANG);
    strcpy(realpath, exe);
  } else {
    strcpy(realpath, real);
  }
  int prepend_target = !(argc > 1 && argv[1] && strcmp(argv[1], "-cc1") == 0);
  const int cap = 262144;
  char *cmd = (char *)malloc(cap);
  if (!cmd) return 1;
  int n = append_quoted(cmd, 0, cap, realpath);
  if (n >= 0 && prepend_target) {
    n += snprintf(cmd + n, cap - n, " --target=%s", SHIM_TARGET);
  }
  for (int i = 1; i < argc && n >= 0 && n < cap; i++) {
    if (n + 1 >= cap) { n = -1; break; }
    cmd[n++] = ' ';
    n = append_quoted(cmd, n, cap, argv[i]);
  }
  if (n < 0 || n >= cap) {
    fprintf(stderr, "shim: command line exceeds %d bytes\n", cap);
    free(cmd);
    return 1;
  }
  STARTUPINFOA si;
  PROCESS_INFORMATION pi;
  ZeroMemory(&si, sizeof(si));
  si.cb = sizeof(si);
  ZeroMemory(&pi, sizeof(pi));
  if (!CreateProcessA(NULL, cmd, NULL, NULL, TRUE, 0, NULL, NULL, &si, &pi)) {
    fprintf(stderr, "shim: CreateProcess failed: %s\r\n", cmd);
    return 1;
  }
  WaitForSingleObject(pi.hProcess, INFINITE);
  DWORD code = 1;
  GetExitCodeProcess(pi.hProcess, &code);
  CloseHandle(pi.hProcess);
  CloseHandle(pi.hThread);
  return (int)code;
}
