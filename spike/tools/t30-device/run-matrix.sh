#!/system/bin/sh
# t30 matrix wrapper: runs dlopen_runner as the APP uid (run-as) so the
# app-private engine node_modules (0700 u0_aXXX) are readable.
# usage: run-matrix.sh <native-matrix.js|prebuild-probe.js|addon-smoke.js> [PROBES]
cd /data/local/tmp/t30-device || exit 1
export DLOPEN_LIBCPP=/data/local/tmp/t30-device/libc++_shared.so
export DLOPEN_LIBNODE=/data/local/tmp/t30-device/libnode.so
if [ -n "$3" ]; then export DLOPEN_PRELOAD="$3"; fi
if [ -n "$2" ]; then export PROBES="$2"; fi
exec ./dlopen_runner "$1"
