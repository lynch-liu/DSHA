# run-arm64-incremental.sh -- t54: incremental rebuild runner (bash side, byte-precise redirect)
# Usage (from repo root, Git Bash):
#   T001_WORK_DIR=C:/LOCAL/DSHA/.build bash engine/build-libnode.sh arm64-v8a
# No --clean: objects up-to-date -> ninja skips, only link+stage re-run.
# Output: $T001_WORK_DIR/t54-arm64-incremental.log (UTF-8, byte-exact via bash redirect).
set -u
cd "$(dirname "$0")/../../../../" || exit 1   # tools/ -> evidence dir -> spike -> repo root
LOG="${T001_WORK_DIR:-C:/LOCAL/DSHA/.build}/t54-arm64-incremental.log"
echo "[t54-incremental] start $(date '+%Y-%m-%d %H:%M:%S')" > "$LOG"
echo "[t54-incremental] work_dir=${T001_WORK_DIR:-C:/LOCAL/DSHA/.build}" >> "$LOG"
echo "[t54-incremental] prebuilts=${LIBNODE_PREBUILTS:-C:/LOCAL/DSHA/repo/engine/prebuilts}" >> "$LOG"
( time bash engine/build-libnode.sh arm64-v8a ) >> "$LOG" 2>&1
rc=$?
echo "[t54-incremental] build rc=$rc" >> "$LOG"
echo "[t54-incremental] end $(date '+%Y-%m-%d %H:%M:%S')" >> "$LOG"
exit $rc
