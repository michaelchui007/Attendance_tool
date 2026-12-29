#!/usr/bin/env bash
# 生成 Python 基准 JSON 并运行 Android Kotlin 引擎的差分测试。
#
# 用法：
#   scripts/run_android_differential.sh 报表1.xlsx [报表2.xlsx ...]
#       每个报表单独作为一个用例。
#   scripts/run_android_differential.sh --merge 报表1.xlsx 报表2.xlsx
#       所有报表合并为一个用例，用于验证多文件合并与来源冲突。
#   scripts/run_android_differential.sh --merge --source-choice 2026-07-01=0123456789abcdef 报表1.xlsx 报表2.xlsx
#       合并时按日期指定冲突来源，标识为 16 位小写十六进制。
#
# 环境变量：
#   ATTENDANCE_PYTHON       指定 Python 解释器，默认优先使用 .venv/bin/python。
#   ATTENDANCE_GRADLE_ARGS  追加给 Gradle 的参数，默认 --offline。
#   JAVA_HOME               未设置时回退到 Android Studio 自带 JBR。
#
# 清单与基准 JSON 写入 apps/android/core/excel/build/differential/，测试按固定路径读取。
# Gradle 守护进程不会继承新的环境变量，所以不能只靠环境变量传递清单路径。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_DIR="$ROOT/apps/android"
MERGE=0
SOURCE_CHOICES=()
PATHS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --merge)
      MERGE=1
      shift
      ;;
    --source-choice)
      [[ $# -ge 2 ]] || { echo "run_android_differential: --source-choice 需要参数" >&2; exit 2; }
      SOURCE_CHOICES+=("$2")
      shift 2
      ;;
    -h|--help)
      sed -n '2,20p' "${BASH_SOURCE[0]}"
      exit 0
      ;;
    *)
      PATHS+=("$1")
      shift
      ;;
  esac
done

if [[ ${#PATHS[@]} -eq 0 ]]; then
  echo "run_android_differential: 请至少提供一个 .xlsx 源报表" >&2
  exit 2
fi

PYTHON="${ATTENDANCE_PYTHON:-}"
if [[ -z "$PYTHON" ]]; then
  if [[ -x "$ROOT/.venv/bin/python" ]]; then
    PYTHON="$ROOT/.venv/bin/python"
  else
    PYTHON="python3"
  fi
fi

if [[ -z "${JAVA_HOME:-}" ]]; then
  STUDIO_JBR="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  if [[ -x "$STUDIO_JBR/bin/java" ]]; then
    export JAVA_HOME="$STUDIO_JBR"
  fi
fi

# 测试工作目录就是 core:excel 模块目录，清单固定写在该模块的 build 目录下。
WORK_DIR="$ANDROID_DIR/core/excel/build/differential"
mkdir -p "$WORK_DIR"

MANIFEST="$WORK_DIR/manifest.json"
SPEC="$WORK_DIR/cases.tsv"
: > "$SPEC"
INDEX=0

run_case() {
  local name="$1"
  shift
  local expected="$WORK_DIR/$name.expected.json"
  if [[ ${#SOURCE_CHOICES[@]} -gt 0 ]]; then
    local args=()
    for choice in "${SOURCE_CHOICES[@]}"; do
      args+=(--source-choice "$choice")
    done
    "$PYTHON" "$ROOT/scripts/engine_json.py" "$@" "${args[@]}" --output "$expected"
  else
    "$PYTHON" "$ROOT/scripts/engine_json.py" "$@" --output "$expected"
  fi
  local joined=""
  for path in "$@"; do
    local absolute
    absolute="$(cd "$(dirname "$path")" && pwd)/$(basename "$path")"
    joined="${joined:+$joined|}$absolute"
  done
  local choice_joined=""
  if [[ ${#SOURCE_CHOICES[@]} -gt 0 ]]; then
    for choice in "${SOURCE_CHOICES[@]}"; do
      choice_joined="${choice_joined:+$choice_joined,}$choice"
    done
  fi
  printf '%s\t%s\t%s\t%s\n' "$name" "$expected" "$joined" "$choice_joined" >> "$SPEC"
}

if [[ $MERGE -eq 1 ]]; then
  run_case "merge" "${PATHS[@]}"
else
  for path in "${PATHS[@]}"; do
    INDEX=$((INDEX + 1))
    SAFE_NAME="$(basename "$path" .xlsx | tr -c 'A-Za-z0-9._-' '-')"
    run_case "case$INDEX-$SAFE_NAME" "$path"
  done
fi

# 用 Python 生成清单，避免路径中的引号和中文破坏 JSON 结构。
"$PYTHON" - "$SPEC" "$MANIFEST" <<'PY'
import json
import sys

spec_path, manifest_path = sys.argv[1], sys.argv[2]
cases = []
with open(spec_path, encoding="utf-8") as handle:
    for line in handle:
        line = line.rstrip("\n")
        if not line:
            continue
        name, expected, paths, choices = line.split("\t")
        cases.append({
            "name": name,
            "paths": [item for item in paths.split("|") if item],
            "sourceChoices": dict(item.split("=", 1) for item in choices.split(",") if item),
            "expected": expected,
        })
with open(manifest_path, "w", encoding="utf-8") as handle:
    json.dump({"cases": cases}, handle, ensure_ascii=False)
PY

echo "差分清单：$MANIFEST"
GRADLE_ARGS="${ATTENDANCE_GRADLE_ARGS:---offline}"
# 清单与基准 JSON 不属于 Gradle 声明的任务输入，必须强制重跑测试任务。
# shellcheck disable=SC2086
set +e
ATTENDANCE_DIFF_MANIFEST="$MANIFEST" \
  "$ANDROID_DIR/gradlew" -p "$ANDROID_DIR" $GRADLE_ARGS \
  :core:excel:test --rerun --tests 'com.attendance.core.excel.EngineDifferentialTest'
STATUS=$?
set -e

if [[ $STATUS -eq 0 ]]; then
  # 通过后清掉清单，避免后续普通 gradle test 误用残留夹具。
  rm -rf "$WORK_DIR"
else
  echo "差分测试失败，清单与基准保留在：$WORK_DIR" >&2
fi
exit $STATUS
