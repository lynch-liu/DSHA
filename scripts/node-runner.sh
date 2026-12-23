#!/system/bin/sh
# node-runner.sh — launch the self-contained arm64 Node runtime under dist/engine/.
#
# Layout (relative to the engine root that holds this script):
#   node-runner.sh
#   bin/                         engine entrypoints (bin/dsh.js, ...)
#   runtime/arm64-v8a/           node-runner ELF, liblogshim.so, libc++_shared.so
#   prebuilts/arm64-v8a/libnode.so
#   native/arm64-v8a/            optional native addons and their shared libraries
#
# STATUS (R4-RUNNER A, 2026-12-23): proof-of-capability payload only.
#   libnode.so is the original baseline (no DT_NEEDED liblog.so); this wrapper
#   therefore uses runtime/arm64-v8a/liblogshim.so. It is NOT a shipping payload.
#   When T001 provides a relinked libnode.so that no longer needs the shim, update
#   this dispatch in one place: do not put liblogshim.so into LD_LIBRARY_PATH.
#   See repo/spike/evidence/R4-RUNNER/README.md.
#
# Caller contract: pass Node arguments only, e.g.
#   ./node-runner.sh -e "console.log(process.version)"
#   ./node-runner.sh bin/dsh.js --profile web ...
# No caller-supplied environment variables or working directory are required:
# this script sets LD_LIBRARY_PATH and runs with cwd = engine root. The original
# caller cwd is available as DSH_RUNNER_CALLER_PWD.

set -u

SELF="$0"
case "$SELF" in
  */*) ;;
  *) SELF="./$SELF" ;;
esac
ENGINE_ROOT=$(CDPATH= cd -- "$(dirname -- "$SELF")" 2>/dev/null && pwd -P) || {
  echo "node-runner: cannot resolve engine root" >&2
  exit 96
}

RUNTIME_DIR="$ENGINE_ROOT/runtime/arm64-v8a"
NODE_DIR="$ENGINE_ROOT/prebuilts/arm64-v8a"
NATIVE_DIR="$ENGINE_ROOT/native/arm64-v8a"
RUNNER="$RUNTIME_DIR/node-runner"

for f in \
  "$RUNNER" \
  "$RUNTIME_DIR/liblogshim.so" \
  "$RUNTIME_DIR/libc++_shared.so" \
  "$NODE_DIR/libnode.so"
do
  if [ ! -f "$f" ] || [ ! -r "$f" ]; then
    echo "node-runner: missing runtime file: $f" >&2
    exit 97
  fi
done

# Required directories come first, so caller LD_LIBRARY_PATH can never redirect
# the baseline lookup to a different libnode/shim. Any caller suffix is kept
# only as an optional extra search path.
LD_LIBRARY_PATH="$RUNTIME_DIR:$NODE_DIR:$NATIVE_DIR${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
export LD_LIBRARY_PATH
export DSH_RUNNER_ENGINE_ROOT="$ENGINE_ROOT"
DSH_RUNNER_CALLER_PWD=$(pwd -P 2>/dev/null || pwd)
export DSH_RUNNER_CALLER_PWD

cd "$ENGINE_ROOT" || exit 98
exec "$RUNNER" "$@"
