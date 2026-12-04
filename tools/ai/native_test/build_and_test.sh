#!/usr/bin/env bash
# Local x86_64 test of the native core with a real model. Developer: @yfeeeee
# Usage: build_and_test.sh [static|dl] <model.gguf> [suite ...]
# Env: LLAMA_CPP_DIR (default app/src/main/cpp/llama.cpp; required if that folder is missing), BUILD_ROOT (default /tmp/ai),
#      JAVA_HOME (optional; found through `javac` otherwise)
set -euo pipefail
MODE="${1:?mode static|dl}"; MODEL="${2:?model path}"; shift 2
HERE="$(cd "$(dirname "$0")" && pwd)"
LLAMA="${LLAMA_CPP_DIR:-$HERE/../../../app/src/main/cpp/llama.cpp}"
[ -f "$LLAMA/CMakeLists.txt" ] || { echo "llama.cpp not found in $LLAMA: clone it (commit from app/src/main/cpp/LLAMA_COMMIT) and set LLAMA_CPP_DIR=/path" >&2; exit 1; }
ROOT="${BUILD_ROOT:-/tmp/ai}"
JDK="${JAVA_HOME:-}"
if [ -z "$JDK" ] && command -v javac >/dev/null; then JDK="$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")"; fi
JNI_OPT=()
if [ -n "$JDK" ] && [ -d "$JDK/include" ]; then JNI_OPT=(-DJNI_INCLUDE_DIRS="$JDK/include;$JDK/include/linux"); fi
B="$ROOT/build-test-$MODE"
DL=OFF; NATIVE=ON
if [ "$MODE" = dl ]; then DL=ON; NATIVE=OFF; fi
cmake -S "$HERE" -B "$B" -G Ninja -DCMAKE_BUILD_TYPE=Release -DLLAMA_CPP_DIR="$LLAMA" \
  -DYFEE_DL_BACKENDS=$DL -DGGML_NATIVE=$NATIVE \
  ${JNI_OPT[@]+"${JNI_OPT[@]}"} >/dev/null
ninja -C "$B" native_test
export YFEE_BACKEND_DIR="$B/libs"
exec "$B/native_test" "$MODEL" "$@"
