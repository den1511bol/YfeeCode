#!/usr/bin/env bash
# Local x86_64 test of the native core with a real model. Developer: @yfeeeee
# Usage: build_and_test.sh [static|dl] <model.gguf> [suite ...]
# Env: LLAMA_CPP_DIR (default /home/user/ggml-org/llama.cpp), BUILD_ROOT (default /tmp/ai)
set -euo pipefail
MODE="${1:?mode static|dl}"; MODEL="${2:?model path}"; shift 2
HERE="$(cd "$(dirname "$0")" && pwd)"
LLAMA="${LLAMA_CPP_DIR:-/home/user/ggml-org/llama.cpp}"
ROOT="${BUILD_ROOT:-/tmp/ai}"
JDK="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
B="$ROOT/build-test-$MODE"
DL=OFF; NATIVE=ON
if [ "$MODE" = dl ]; then DL=ON; NATIVE=OFF; fi
cmake -S "$HERE" -B "$B" -G Ninja -DCMAKE_BUILD_TYPE=Release -DLLAMA_CPP_DIR="$LLAMA" \
  -DYFEE_DL_BACKENDS=$DL -DGGML_NATIVE=$NATIVE \
  -DJNI_INCLUDE_DIRS="$JDK/include;$JDK/include/linux" >/dev/null
ninja -C "$B" native_test
export YFEE_BACKEND_DIR="$B/libs"
exec "$B/native_test" "$MODEL" "$@"
