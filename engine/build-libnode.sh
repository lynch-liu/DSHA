#!/usr/bin/env bash
# T001 / T001-X64 — reproducible Windows-host cross build of Node.js v24.22.3
# libnode.so for Android. Run from Git Bash:
#   bash repo/engine/build-libnode.sh [arm64-v8a|x86_64]
# The default ABI is arm64-v8a (original T001 path and .build work directory).
# Key invariants (details and pitfalls in engine/README.md):
#   - obj.host V8 uses the ARM64 target defines + V8's arm64 simulator on x64
#     Windows; do not retarget only the host compile defines to V8_TARGET_ARCH_X64.
#   - Host tools are MinGW GCC; the patched HeapEntry assertion accepts GCC's
#     48-byte layout. Target code is always compiled by NDK r30 clang.
#   - The addon check is host-side compile + dynamic symbol verification only;
#     device dlopen/call belongs to S-1/S-2 on an Android runtime.
# Each ABI has its own default work directory: arm64-v8a -> .build (legacy,
# default unchanged), x86_64 -> .build-x86_64. They must not share out/Release:
# configure owns that directory and arm64 artifacts are never rebuilt by an x64
# invocation. T001_WORK_DIR still overrides either default.
# A completely fresh arm64 build in a separate work directory:
#   T001_WORK_DIR=/c/LOCAL/DSHA/.build-repro bash repo/engine/build-libnode.sh --clean
# Reusing a work directory resumes already-produced object files. No binary in
# engine/prebuilts or this script is edited by hand between steps.
# t61 real mtime incremental build (needs a complete existing build state):
#   bash repo/engine/build-libnode.sh x86_64 --incremental
# recompiles only tasks whose sources are newer than their objects, then re-links;
# the output is byte-identical to the full build. Without the flag the historical
# state-based no-op re-run is kept unchanged.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd -W 2>/dev/null || (cd "$SCRIPT_DIR/.." && pwd))"
WORKSPACE_ROOT="$(cd "$REPO_ROOT/.." && pwd -W 2>/dev/null || (cd "$REPO_ROOT/.." && pwd))"
TOOLS="$REPO_ROOT/engine/tools"
WORK_DIR="${T001_WORK_DIR:-$WORKSPACE_ROOT/.build}"
NDK_ROOT="${ANDROID_NDK_ROOT:-${ANDROID_NDK_HOME:-C:/Android/ndk/android-ndk-r30}}"
# ANDROID_API decides the native libc symbol dependencies of the build: every
# object is compiled and linked against android-<ANDROID_API>, so it must be
# kept at the engine's floor (26) and must never be raised to chase APK
# requirements.
# APK_MIN_SDK is the application-layer minimum (the APK manifest's
# minSdkVersion): a packaging/packaging-only constraint — it has no effect on
# this script's compile or link, and raising it must not change ANDROID_API.
# Keep the two apart deliberately (U-1 review note).
ANDROID_API="${ANDROID_API:-26}"
APK_MIN_SDK="${APK_MIN_SDK:-31}"
JOBS="${T001_JOBS:-14}"
PREBUILTS_DIR="${LIBNODE_PREBUILTS:-$REPO_ROOT/engine/prebuilts}"
RECONFIGURE=0
CLEAN=0
INCREMENTAL=0
SKIP_HELLO="${T001_SKIP_HELLO:-0}"
ABI="arm64-v8a"
ABI_EXPLICIT=0

usage() {
  cat <<'EOF'
Usage: bash repo/engine/build-libnode.sh [arm64-v8a|x86_64] [--reconfigure] [--clean] [--skip-hello] [--incremental]
  ABI            target Android ABI; default arm64-v8a (x86_64 is the second ABI)
  --reconfigure  re-run configure.py and re-extract the Ninja command list
  --clean        remove out/Release + executor state, then reconfigure
  --skip-hello   stop after staging (diagnostics only; not a DoD pass)
  --incremental  t61: real mtime incremental build — recompile only tasks whose
                 sources (dep-file aware, headers included) are newer than their
                 object files, then re-run ar/link/gen. Requires an existing
                 work directory with complete build state; with --clean it is
                 meaningless (full rebuild happens anyway). The produced
                 libnode.so is byte-identical to the full build (deterministic
                 pipeline; see spike/evidence/T001-INCREMENTAL/). Default off:
                 without the flag the historical state-based no-op re-run is
                 kept unchanged.
Environment overrides: T001_WORK_DIR (must be per-ABI; defaults .build for
  arm64-v8a and .build-x86_64 for x86_64), T001_JOBS, ANDROID_NDK_ROOT,
  ANDROID_API, PYTHON, MINGW_BIN, NINJA_EXE, GIT_USR_BIN, LIBNODE_PREBUILTS,
  T001_TOOL_CACHE. Host MinGW/Ninja are bootstrapped automatically if absent.
  ANDROID_API vs APK_MIN_SDK (kept deliberately separate):
    ANDROID_API (default 26)  native compile/link target: decides which libc
                              symbols the .so depends on. Keep at the engine
                              floor; never raise it for packaging reasons.
    APK_MIN_SDK (default 31)  application-layer minimum (manifest minSdkVersion):
                              packaging/APK-constraint only; this script never
                              uses it for compiling or linking.
  Link/log switches (T001-L, CI 复现口径):
    LIBNODE_LINK_LOG (default 1)  link with -llog so DT_NEEDED gains liblog.so;
                                  device loads then need no liblogshim.so.
                                  0 = reproduce the old baseline link (shim
                                  required) for CI comparison.
    LIBNODE_STRIP (default 0)     after staging, emit
                                  prebuilts/<abi>/libnode.so.stripped
                                  (llvm-objcopy --strip-all) for size accounting;
                                  the staged libnode.so itself stays unstripped
                                  for crash-stack symbolication.
EOF
}
for arg in "$@"; do
  case "$arg" in
    --reconfigure) RECONFIGURE=1 ;;
    --clean) CLEAN=1; RECONFIGURE=1 ;;
    --incremental) INCREMENTAL=1 ;;
    --skip-hello) SKIP_HELLO=1 ;;
    -h|--help) usage; exit 0 ;;
    arm64-v8a|arm64|aarch64|x86_64|x86_64-linux-android)
      if [ "$ABI_EXPLICIT" = 1 ]; then echo "multiple ABI arguments: $arg" >&2; usage >&2; exit 2; fi
      case "$arg" in
        arm64*) ABI=arm64-v8a ;;
        *) ABI=x86_64 ;;
      esac
      ABI_EXPLICIT=1 ;;
    *) echo "unknown option or ABI: $arg" >&2; usage >&2; exit 2 ;;
  esac
done
if [ "$SKIP_HELLO" != 0 ]; then SKIP_HELLO=1; fi
if [ "$INCREMENTAL" = 1 ] && [ "$CLEAN" = 1 ]; then
  echo "[build] note: --incremental with --clean is meaningless (full rebuild); running full" >&2
fi
case "$ABI" in
  arm64-v8a) TARGET_CPU=arm64; DEFAULT_WORK_DIR="$WORKSPACE_ROOT/.build"; EVIDENCE_NAME=T001 ;;
  x86_64)    TARGET_CPU=x64;   DEFAULT_WORK_DIR="$WORKSPACE_ROOT/.build-x86_64"; EVIDENCE_NAME=T001-X64 ;;
esac
WORK_DIR="${T001_WORK_DIR:-$DEFAULT_WORK_DIR}"
# Derive all per-ABI paths only after the final WORK_DIR is known.  Computing
# these before ABI parsing used to point an x86_64 invocation at arm64 .build.
NODE_SRC="$WORK_DIR/node-src"
NINJA_FILE="$WORK_DIR/ninja-commands.txt"

winpath() {
  if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else printf '%s\n' "${1//\\//}"; fi
}
WORK_DIR="$(winpath "$WORK_DIR")"
NODE_SRC="$(winpath "$NODE_SRC")"
NINJA_FILE="$(winpath "$NINJA_FILE")"
NDK_ROOT="$(winpath "$NDK_ROOT")"
PREBUILTS_DIR="$(winpath "$PREBUILTS_DIR")"

# Git Bash may resolve python to the Microsoft Store placeholder; probe it.
find_python() {
  local c
  for c in "${PYTHON:-}" "$(command -v python3 2>/dev/null || true)" \
           "$(command -v python 2>/dev/null || true)" \
           "/c/Users/$USERNAME/AppData/Local/Programs/Python/Python312/python.exe"; do
    [ -n "$c" ] || continue
    if "$c" -c 'import sys; sys.exit(0 if sys.version_info >= (3,10) else 1)' >/dev/null 2>&1; then
      printf '%s\n' "$c"; return 0
    fi
  done
  return 1
}
PY="$(find_python)" || { echo "Python >=3.10 not found; set PYTHON" >&2; exit 1; }
echo "[build] repository : $REPO_ROOT"
echo "[build] work dir   : $WORK_DIR"
echo "[build] target     : Node v24.22.3 / Android $ABI (--dest-cpu=$TARGET_CPU) / API $ANDROID_API (native) / APK_MIN_SDK $APK_MIN_SDK (manifest only)"
echo "[build] python     : $PY"
echo "[build] ndk        : $NDK_ROOT"
if [ ! -f "$NDK_ROOT/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe" ]; then
  echo "NDK r30 clang++ not found under $NDK_ROOT (set ANDROID_NDK_ROOT)" >&2; exit 1
fi
NINJA_EXE="${NINJA_EXE:-}"
if [ -z "$NINJA_EXE" ]; then
  # A second-ABI work directory may reuse the already bootstrapped tools in
  # the arm64 .build directory; they are host tools, not target artifacts.
  for n in "$WORK_DIR/ninja-new/ninja.exe" "$WORK_DIR/host-tools/ninja.exe" \
           "$WORKSPACE_ROOT/.build/ninja-new/ninja.exe" "$WORKSPACE_ROOT/.build/host-tools/ninja.exe"; do
    if [ -f "$n" ]; then NINJA_EXE="$n"; break; fi
  done
fi
MINGW_BIN="${MINGW_BIN:-}"
if [ -z "$MINGW_BIN" ]; then
  for m in "$WORK_DIR/mingw64/bin" "$WORK_DIR/host-tools/mingw64/bin" \
           "$WORKSPACE_ROOT/.build/mingw64/bin" "$WORKSPACE_ROOT/.build/host-tools/mingw64/bin"; do
    if [ -f "$m/g++.exe" ] && [ -f "$m/gcc.exe" ]; then MINGW_BIN="$m"; break; fi
  done
fi
if [ -z "$NINJA_EXE" ] || [ -z "$MINGW_BIN" ]; then
  echo "[build] bootstrapping pinned Windows host tools (Ninja wheel + MinGW-w64)"
  "$PY" "$TOOLS/bootstrap_host_tools.py" --tools-dir "$WORK_DIR/host-tools" \
     --cache-dir "${T001_TOOL_CACHE:-$WORK_DIR/host-tools/downloads}"
  [ -n "$NINJA_EXE" ] || NINJA_EXE="$WORK_DIR/host-tools/ninja.exe"
  [ -n "$MINGW_BIN" ] || MINGW_BIN="$WORK_DIR/host-tools/mingw64/bin"
fi
NINJA_EXE="$(winpath "$NINJA_EXE")"
MINGW_BIN="$(winpath "$MINGW_BIN")"
GIT_USR_BIN="${GIT_USR_BIN:-$(winpath /usr/bin)}"
echo "[build] mingw      : $MINGW_BIN"
echo "[build] ninja      : $NINJA_EXE ($("$NINJA_EXE" --version))"
echo "[build] jobs       : $JOBS"

if [ "$CLEAN" = 1 ]; then
  echo "[build] clean: removing out/Release, extracted commands and executor state"
  rm -rf "$NODE_SRC/out/Release" "$WORK_DIR/t001_failures" "$WORK_DIR/failures"
  rm -f "$NINJA_FILE" "$WORK_DIR/build-meta.json" "$WORK_DIR/t001-exec.log" "$WORK_DIR/t001-x64-exec.log" "$WORK_DIR/libnode-exec.log"
fi

echo "== [1/4] prepare: clone/pin, host patches, configure, gyp fixups, command list =="
PREP_ARGS=(--node-src "$NODE_SRC" --work-dir "$WORK_DIR" --ndk-root "$NDK_ROOT"
  --mingw-bin "$MINGW_BIN" --python "$PY" --ninja "$NINJA_EXE" --api "$ANDROID_API" --abi "$ABI")
if [ "$RECONFIGURE" = 1 ]; then PREP_ARGS+=(--reconfigure); fi
"$PY" "$TOOLS/prepare_libnode_build.py" "${PREP_ARGS[@]}"
[ -f "$NINJA_FILE" ] || { echo "prepare did not produce $NINJA_FILE" >&2; exit 1; }

echo "== [2/4] compile + link via libnode_exec.py (direct argv; Ninja only supplied the graph) =="
echo "    LIBNODE_LINK_LOG=${LIBNODE_LINK_LOG:-1} (1 = link -llog -> DT_NEEDED liblog.so)"
if [ "$INCREMENTAL" = 1 ]; then
  echo "    INCREMENTAL=1: recompile only source-newer tasks (dep-file aware); default off = state-based no-op re-run"
fi
EXEC_LOG="$WORK_DIR/t001-exec.log"
if [ "$ABI" = x86_64 ]; then EXEC_LOG="$WORK_DIR/t001-x64-exec.log"; fi
EXEC_ARGS=(--commands "$NINJA_FILE" --out "$NODE_SRC/out/Release" \
  --jobs "$JOBS" --log "$EXEC_LOG" --faildir "$WORK_DIR/t001_failures" \
  --mingw "$MINGW_BIN" --ndk-bin "$NDK_ROOT/toolchains/llvm/prebuilt/windows-x86_64/bin" \
  --git-usr-bin "$GIT_USR_BIN" --api "$ANDROID_API" --abi "$ABI")
if [ "$INCREMENTAL" = 1 ]; then EXEC_ARGS+=(--incremental); fi
set +e
"$PY" -u "$TOOLS/libnode_exec.py" "${EXEC_ARGS[@]}"
rc=$?
set -e
if [ "$rc" != 0 ]; then
  echo "[build] executor FAILED rc=$rc; see $EXEC_LOG and $WORK_DIR/t001_failures" >&2
  exit "$rc"
fi

echo "== [3/4] stage libnode.so + public headers into prebuilts =="
"$PY" "$TOOLS/stage_libnode.py" --node-src "$NODE_SRC" --prebuilts "$PREBUILTS_DIR" --abi "$ABI"

if [ "${LIBNODE_STRIP:-0}" = "1" ]; then
  echo "== [3.5/4] LIBNODE_STRIP=1: emitting stripped copy for size accounting"
  cp "$PREBUILTS_DIR/$ABI/libnode.so" "$PREBUILTS_DIR/$ABI/libnode.so.stripped"
  "$NDK_ROOT/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-objcopy.exe" --strip-all "$PREBUILTS_DIR/$ABI/libnode.so.stripped"
fi

if [ "$SKIP_HELLO" = 1 ]; then
  echo "[build] staging complete; hello-addon skipped explicitly"; exit 0
fi
echo "== [4/4] cross-compile N-API hello-addon against staged headers =="
POWERSHELL="$(command -v powershell.exe || command -v powershell || true)"
[ -n "$POWERSHELL" ] || { echo "PowerShell not found for build-addon.ps1" >&2; exit 1; }
ADDON_OUT="$TOOLS/hello-addon/hello-addon.so"
if [ "$ABI" = x86_64 ]; then ADDON_OUT="$TOOLS/hello-addon/hello-addon-x86_64.so"; fi
"$POWERSHELL" -NoProfile -ExecutionPolicy Bypass -File "$TOOLS/hello-addon/build-addon.ps1" \
  -RepoRoot "$REPO_ROOT" -Prebuilts "$PREBUILTS_DIR/$ABI" -ABI "$ABI" -Output "$ADDON_OUT" \
  -NdkBin "$NDK_ROOT/toolchains/llvm/prebuilt/windows-x86_64/bin" \
  -EvidenceDir "$REPO_ROOT/spike/evidence/$EVIDENCE_NAME/hello-addon"
echo "[build] PASS (host-side): $ABI libnode.so, staged headers, and hello-addon ABI verified; device dlopen is S-1/S-2"
