#!/usr/bin/env bash
# ci-lint.sh — t62 §四①：仓库脚本 lint runner（CI 与本机共用同一份命令）。
#
# 检查面（全部基于 git ls-files 的 tracked 件，自动跟随入库面变化）：
#   1. *.sh            → bash -n（语法）
#   2. *.py            → python ast.parse（语法，等价 py_compile 且不落 __pycache__）
#   3. *.mjs / *.js    → node --check（无 node 的环境记 SKIP，不冒充通过）
#   4. .github/workflows/*.yml → python yaml.safe_load（结构）
#
# --demo-fail：负例自检——临时造语法坏件，验证每条检查真的会红，验完即删。
# 用法：bash engine/tools/ci-lint.sh [--demo-fail]
set -u

ROOT="$(git rev-parse --show-toplevel 2>/dev/null)" || { echo "FATAL: not a git repo" >&2; exit 2; }
cd "$ROOT" || exit 2

PASS=0; FAIL=0; SKIP=0
declare -a FAILURES

note_fail() { FAILURES+=("$1"); FAIL=$((FAIL+1)); }
note_pass() { PASS=$((PASS+1)); }
note_skip() { SKIP=$((SKIP+1)); }

# ---- python 解析（避开 WindowsApps 的 python stub：stub 静默 exit 1）----
resolve_python() {
  for c in python python3 py; do
    if command -v "$c" >/dev/null 2>&1 && "$c" -c "import sys" >/dev/null 2>&1; then
      printf '%s' "$c"; return 0
    fi
  done
  for p in \
    "/c/Users/ishan/AppData/Local/Programs/Python/Python312/python.exe" \
    "/c/Python312/python.exe"; do
    [ -x "$p" ] && { printf '%s' "$p"; return 0; }
  done
  return 1
}
PY="$(resolve_python || true)"
if [ -z "$PY" ]; then
  echo "WARN: no usable python found; python/yaml checks skipped locally (CI runner provides python3)"
fi
PY_ABLE=0; [ -n "$PY" ] && PY_ABLE=1
# PyYAML 可用性（CI runner 预装 python3-yaml；本机可能没有 → 记 SKIP 不冒充通过）
YAML_ABLE=0
if [ "$PY_ABLE" -eq 1 ]; then
  "$PY" -c "import yaml" >/dev/null 2>&1 && YAML_ABLE=1
fi

# ---- 1. bash -n ----
check_sh() {
  local f="$1"
  if bash -n "$f" 2>/tmp/t62-sh-err; then note_pass; else
    note_fail "bash -n FAILED: $f ($(head -c 200 /tmp/t62-sh-err | tr '\n' ' '))"
  fi
}

# ---- 2. python ast.parse ----
check_py() {
  local f="$1"
  if [ "$PY_ABLE" -eq 0 ]; then note_skip; return; fi
  if "$PY" -c "import ast,sys; ast.parse(open(sys.argv[1],encoding='utf-8').read())" "$f" 2>/tmp/t62-py-err; then note_pass
  else note_fail "python ast.parse FAILED: $f ($(head -c 200 /tmp/t62-py-err | tr '\n' ' '))"
  fi
}

# ---- 3. node --check ----
have_node=0
command -v node >/dev/null 2>&1 && have_node=1
check_js() {
  local f="$1"
  if [ "$have_node" -eq 0 ]; then SKIP=$((SKIP+1)); return; fi
  if node --check "$f" 2>/tmp/t62-js-err; then note_pass; else
    note_fail "node --check FAILED: $f ($(head -c 200 /tmp/t62-js-err | tr '\n' ' '))"
  fi
}

# ---- 4. yaml ----
check_yml() {
  local f="$1"
  if [ "$YAML_ABLE" -eq 0 ]; then note_skip; return; fi
  if "$PY" -c "import yaml,sys; yaml.safe_load(open(sys.argv[1],encoding='utf-8'))" "$f" 2>/tmp/t62-yml-err; then note_pass
  else note_fail "yaml.safe_load FAILED: $f ($(head -c 200 /tmp/t62-yml-err | tr '\n' ' '))"
  fi
}

run_all() {
  # core.quotepath=false：非 ASCII 文件名不被 git 加引号转义（否则 ast.parse 收到带引号的假路径）
  # 检查面排除 spike/：实验与证据区（历史记录 + 一次性脚本），不是维护中的仓库脚本；
  # 证据件按惯例保持入库原样（不许为过 lint 改写历史记录）。2027-01-01 队长（D-QA-27）。
  EXCL=':(exclude)spike/*'
  while IFS= read -r f; do [ -n "$f" ] && check_sh "$f"; done < <(git -c core.quotepath=false ls-files '*.sh' $EXCL)
  while IFS= read -r f; do [ -n "$f" ] && check_py "$f"; done < <(git -c core.quotepath=false ls-files '*.py' $EXCL)
  while IFS= read -r f; do [ -n "$f" ] && check_js "$f"; done < <(git -c core.quotepath=false ls-files '*.mjs' '*.js' $EXCL)
  while IFS= read -r f; do [ -n "$f" ] && check_yml "$f"; done < <(git -c core.quotepath=false ls-files '.github/workflows/*.yml')
}

report() {
  echo "---- lint summary: pass=$PASS fail=$FAIL skip=$SKIP"
  if [ "$FAIL" -gt 0 ]; then
    printf '%s\n' "${FAILURES[@]}" | sed 's/^/  FAIL /'
    return 1
  fi
  return 0
}

# ---- 负例自检（--demo-fail）----
demo_fail() {
  local TMP; TMP="$(mktemp -d)"
  local ok=1
  [ "$PY_ABLE" -eq 0 ] && { echo "NEG-SELF-TEST: SKIPPED (no python)"; rm -rf "$TMP"; return 0; }
  # 坏 shell
  printf '%s\n' 'if [ then' > "$TMP/bad.sh"
  bash -n "$TMP/bad.sh" 2>/dev/null && { echo "NEG-SELF-TEST: bash -n did NOT catch bad shell"; ok=0; } || echo "NEG-SELF-TEST: bash -n caught bad shell OK"
  # 坏 python
  printf '%s\n' 'def broken(:\n    pass\n' > "$TMP/bad.py"
  "$PY" -c "import ast,sys; ast.parse(open(sys.argv[1],encoding='utf-8').read())" "$TMP/bad.py" 2>/dev/null && { echo "NEG-SELF-TEST: ast.parse did NOT catch bad python"; ok=0; } || echo "NEG-SELF-TEST: ast.parse caught bad python OK"
  # 坏 yaml
  printf '%s\n' 'job: [unclosed' > "$TMP/bad.yml"
  if [ "$YAML_ABLE" -eq 1 ]; then
    "$PY" -c "import yaml,sys; yaml.safe_load(open(sys.argv[1],encoding='utf-8'))" "$TMP/bad.yml" 2>/dev/null && { echo "NEG-SELF-TEST: yaml.safe_load did NOT catch bad yaml"; ok=0; } || echo "NEG-SELF-TEST: yaml.safe_load caught bad yaml OK"
  else
    echo "NEG-SELF-TEST: yaml SKIPPED (no PyYAML)"
  fi
  # 好件对照（不得误红）
  printf '%s\n' '#!/usr/bin/env bash' 'echo ok' > "$TMP/good.sh"
  bash -n "$TMP/good.sh" 2>/dev/null || { echo "NEG-SELF-TEST: bash -n false-FAILED good shell"; ok=0; } || echo "NEG-SELF-TEST: bash -n passed good shell (control) OK"
  rm -rf "$TMP"
  [ "$ok" -eq 1 ] && { echo "NEG-SELF-TEST: ALL OK"; return 0; } || { echo "NEG-SELF-TEST: FAILED"; return 1; }
}

if [ "${1:-}" = "--demo-fail" ]; then
  run_all || true
  report || true
  echo "=== negative self-test ==="
  demo_fail
  exit $?
fi

run_all
report
