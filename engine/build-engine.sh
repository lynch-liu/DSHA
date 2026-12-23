#!/usr/bin/env bash
# T102-PREP · 引擎出包入口草案（依据 engine/dist-payload-plan.md 定稿 v1.0 §5.3）。
#
# 用法：
#   bash engine/build-engine.sh --release        [参数...]   # 真机前/发布线可用；需完整真实暂存树与预编译产物
#   bash engine/build-engine.sh --dry-run-fixture [参数...]  # 本机干跑（合成夹具亦可）；产物不可发布
#   bash engine/build-engine.sh --release|--dry-run-fixture --layout apk-embed --abis arm64-v8a[,x86_64] [参数...]
#                                                            # T14 内嵌暂存树（assets/engine + lib/<abi>）；默认 --layout zip 完全沿用 t3 产物
#   完整参数：bash engine/build-engine.sh --help（内嵌：bash engine/build-engine.sh --layout apk-embed --help）
#
# 本脚本只做“收口打包”：验证台账报告/预编译清单/前端 dist → 注入前端锚点并静态自检
# → 确定性 engine.zip + engine-manifest.json + engine.sha256 + 体积报告。
# 不执行 npm/pnpm 安装、不应用补丁、不生成内联产物；这些由上游装配 job/步骤在临时树完成（见 README）。
# 环境变量：NODE（Node >= 22 可执行文件，默认 PATH 中的 node）；OUT_DIR（未显式传 --out 时的输出目录）。
# 兼容 macOS Bash 3.2 / Linux / Git Bash：不使用关联数组、mapfile 等 Bash 4+ 特性。
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="$(cd -- "$SCRIPT_DIR/.." && pwd)"

MODE=""
OUT_ARG=""
HELP_ONLY=""
LAYOUT=""
APK_ONLY_SEEN=""
ARGS=()
APK_ARGS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --release|--dry-run-fixture)
      if [[ -z "$MODE" ]]; then
        MODE="$1"
      elif [[ "$MODE" != "$1" ]]; then
        echo "[build-engine] 错误: --release 与 --dry-run-fixture 只能选择一个" >&2
        exit 2
      fi
      ARGS+=("$1")
      shift
      ;;
    --release=*|--dry-run-fixture=*)
      echo "[build-engine] 错误: 模式开关不接受取值（请写 --release 或 --dry-run-fixture）" >&2
      exit 2
      ;;
    -h|--help)
      HELP_ONLY="1"
      shift
      ;;
    --layout)
      if [[ $# -lt 2 ]]; then
        echo "[build-engine] 错误: --layout 缺少取值（zip 或 apk-embed）" >&2
        exit 2
      fi
      if [[ -n "$LAYOUT" && "$LAYOUT" != "$2" ]]; then
        echo "[build-engine] 错误: --layout 只能指定一次" >&2
        exit 2
      fi
      LAYOUT="$2"
      shift 2
      ;;
    --layout=*)
      LAYOUT_VALUE="${1#--layout=}"
      if [[ -z "$LAYOUT_VALUE" ]]; then
        echo "[build-engine] 错误: --layout= 不能为空（zip 或 apk-embed）" >&2
        exit 2
      fi
      if [[ -n "$LAYOUT" && "$LAYOUT" != "$LAYOUT_VALUE" ]]; then
        echo "[build-engine] 错误: --layout 只能指定一次" >&2
        exit 2
      fi
      LAYOUT="$LAYOUT_VALUE"
      shift
      ;;
    --abis|--prebuilts-root|--runtime-libs)
      if [[ $# -lt 2 ]]; then
        echo "[build-engine] 错误: $1 缺少取值" >&2
        exit 2
      fi
      APK_ONLY_SEEN="1"
      APK_ARGS+=("$1" "$2")
      shift 2
      ;;
    --abis=*|--prebuilts-root=*|--runtime-libs=*)
      APK_VALUE="${1#*=}"
      if [[ -z "$APK_VALUE" ]]; then
        echo "[build-engine] 错误: ${1%%=*} 不能为空" >&2
        exit 2
      fi
      APK_ONLY_SEEN="1"
      APK_ARGS+=("$1")
      shift
      ;;
    --out)
      if [[ $# -lt 2 ]]; then
        echo "[build-engine] 错误: --out 缺少目录参数" >&2
        exit 2
      fi
      OUT_ARG="$2"
      ARGS+=("$1" "$2")
      shift 2
      ;;
    --out=*)
      OUT_ARG="${1#--out=}"
      if [[ -z "$OUT_ARG" ]]; then
        echo "[build-engine] 错误: --out= 不能为空" >&2
        exit 2
      fi
      ARGS+=("$1")
      shift
      ;;
    *)
      ARGS+=("$1")
      shift
      ;;
  esac
done

if [[ -z "$LAYOUT" ]]; then
  LAYOUT="zip"
fi
if [[ "$LAYOUT" != "zip" && "$LAYOUT" != "apk-embed" ]]; then
  echo "[build-engine] 错误: 不支持的 --layout=$LAYOUT（仅 zip 或 apk-embed）" >&2
  exit 2
fi
if [[ "$LAYOUT" == "zip" && -n "$APK_ONLY_SEEN" ]]; then
  echo "[build-engine] 错误: --abis / --prebuilts-root / --runtime-libs 只用于 --layout apk-embed" >&2
  exit 2
fi

NODE_EXE="${NODE:-${NODE_BIN:-node}}"

if [[ "$NODE_EXE" == */* || "$NODE_EXE" == *\\* ]]; then
  if [[ ! -x "$NODE_EXE" ]]; then
    echo "[build-engine] 错误: 指定的 NODE 不可执行：$NODE_EXE" >&2
    exit 127
  fi
elif ! command -v "$NODE_EXE" >/dev/null 2>&1; then
  echo "[build-engine] 错误: 找不到 Node（需要 >= 22）。请安装 Node 或通过环境变量 NODE 指定可执行文件。" >&2
  exit 127
fi

NODE_VERSION_STR="$("$NODE_EXE" -p 'process.versions.node' 2>/dev/null || true)"
if [[ -z "$NODE_VERSION_STR" ]]; then
  echo "[build-engine] 错误: 无法运行 Node：$NODE_EXE" >&2
  exit 127
fi
NODE_MAJOR="${NODE_VERSION_STR%%.*}"
if ! [[ "$NODE_MAJOR" =~ ^[0-9]+$ ]] || [[ "$NODE_MAJOR" -lt 22 ]]; then
  echo "[build-engine] 错误: 需要 Node >= 22，当前 v$NODE_VERSION_STR（$NODE_EXE）" >&2
  exit 1
fi

if [[ -n "$HELP_ONLY" ]]; then
  if [[ "$LAYOUT" == "apk-embed" ]]; then
    exec "$NODE_EXE" "$SCRIPT_DIR/tools/engine-apk-embed.mjs" --help
  fi
  exec "$NODE_EXE" "$SCRIPT_DIR/tools/engine-pack.mjs" --help
fi
if [[ "$MODE" == "" ]]; then
  echo "[build-engine] 错误: 必须指定 --release 或 --dry-run-fixture（--help 查看用法）" >&2
  exit 2
fi
if [[ "$MODE" == "--release" ]]; then
  echo "[build-engine] 模式: release（发布件；须提供显式 --engine-version 与 dist job outputs 期望值）"
else
  echo "[build-engine] 模式: dry-run-fixture（本机干跑试跑件，releaseEligible=false，不可发布）"
fi
echo "[build-engine] runtime: $NODE_EXE (v$NODE_VERSION_STR) · repo: $REPO_DIR"
if [[ -z "$OUT_ARG" ]]; then
  if [[ -n "${OUT_DIR:-}" ]]; then
    echo "[build-engine] 输出目录（来自 OUT_DIR）: $OUT_DIR"
  else
  echo "[build-engine] 输出目录（默认）: $REPO_DIR/out/engine"
fi
fi
if [[ "$LAYOUT" == "apk-embed" ]]; then
  echo "[build-engine] layout: apk-embed（T14 内嵌暂存树草案；只产 assets/engine + lib/<abi> + 清单，不构建/签名 APK）"
  exec "$NODE_EXE" "$SCRIPT_DIR/tools/engine-apk-embed.mjs" "${ARGS[@]}" "${APK_ARGS[@]}"
fi

exec "$NODE_EXE" "$SCRIPT_DIR/tools/engine-pack.mjs" "${ARGS[@]}"
