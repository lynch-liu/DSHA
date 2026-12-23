#!/usr/bin/env bash
# t39 / T001-X64-REPRO - whole-line clean rebuild runner (host side only, no adb/emulator).
# Raw stdout+stderr is redirected INSIDE bash so the evidence file is byte-exact
# (a PowerShell 5.1 `*>>` attempt produced a UTF-16LE/ErrorRecord-mixed file - see
# README section "遗留/坑").
#
# Two deliberate deviations from the bare card command, both recorded in README.md:
#   1. LIBNODE_PREBUILTS -> repo/out/T001-X64-REPRO/prebuilts  (gitignored scratch
#      tree) so staging can never overwrite the b497c3cc baseline under
#      engine/prebuilts/{x86_64,arm64-v8a}. The reconcile compares scratch against
#      the 00-pre-*.txt inventory instead.
#   2. --skip-hello on the scripted line, because build-libnode.sh hardcodes step
#      [4/4] -EvidenceDir to spike/evidence/T001-X64/hello-addon, which is ANOTHER
#      card's committed (git-tracked) evidence. Step [4/4] is then run separately
#      with the same arguments pointed at this card's evidence dir
#      (tools/run-addon-step.ps1).
set -u
REPO=/c/LOCAL/DSHA/repo
SCRATCH=$REPO/out/T001-X64-REPRO
RAW=$SCRATCH/build-raw.txt
mkdir -p "$SCRATCH/prebuilts"
cd "$REPO" || exit 3
export LIBNODE_PREBUILTS='C:/LOCAL/DSHA/repo/out/T001-X64-REPRO/prebuilts'

{
  echo '# t39 whole-line clean rebuild - raw stdout+stderr (byte-exact, redirected inside bash)'
  echo "# started_local=$(date '+%Y-%m-%d %H:%M:%S') epoch=$(date +%s)"
  echo "# bash_version=$BASH_VERSION"
  echo "# cwd=$REPO"
  echo '# command=bash engine/build-libnode.sh x86_64 --clean --skip-hello'
  echo "# env LIBNODE_PREBUILTS=$LIBNODE_PREBUILTS"
  echo "# env T001_WORK_DIR=${T001_WORK_DIR:-<unset; script default C:/LOCAL/DSHA/.build-x86_64>}"
  echo "# env T001_JOBS=${T001_JOBS:-<unset; script default 14>}"
  echo '#----------------------------------------------------------------------'
} > "$RAW"

t0=$SECONDS
bash engine/build-libnode.sh x86_64 --clean --skip-hello >> "$RAW" 2>&1
rc=$?

{
  echo '#----------------------------------------------------------------------'
  echo "# exit_code=$rc"
  echo "# ended_local=$(date '+%Y-%m-%d %H:%M:%S') epoch=$(date +%s)"
  echo "# wall_seconds=$((SECONDS - t0))"
} >> "$RAW"

echo "BUILD_DONE rc=$rc raw=$RAW"
exit "$rc"
