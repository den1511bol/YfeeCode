#!/usr/bin/env bash
# Builds llm_eval (host, x86_64) against llm_core + llama.cpp. Developer: @yfeeeee
# Usage: build_eval.sh [static|dl]   (default static = GGML_NATIVE, fastest on the build machine)
# Env: LLAMA_CPP_DIR (default /home/user/ggml-org/llama.cpp), BUILD_ROOT (default /tmp/ai)
# Prints the path of the built binary on the last line.
set -euo pipefail
MODE="${1:-static}"
HERE="$(cd "$(dirname "$0")" && pwd)"
LLAMA="${LLAMA_CPP_DIR:-/home/user/ggml-org/llama.cpp}"
ROOT="${BUILD_ROOT:-/tmp/ai}"
B="$ROOT/build-eval-$MODE"
DL=OFF; NATIVE=ON
if [ "$MODE" = dl ]; then DL=ON; NATIVE=OFF; fi
cmake -S "$HERE" -B "$B" -G Ninja -DCMAKE_BUILD_TYPE=Release -DLLAMA_CPP_DIR="$LLAMA" \
  -DYFEE_DL_BACKENDS=$DL -DGGML_NATIVE=$NATIVE >/dev/null
ninja -C "$B" llm_eval >&2
echo "$B/llm_eval"
