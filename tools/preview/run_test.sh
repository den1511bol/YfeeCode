#!/usr/bin/env bash
# YfeeCode — developer: @yfeeeee
# Compiles tools/preview/LivePreviewTest.kt together with LivePreview.kt using kotlin-compiler-embeddable from the Gradle
# distribution (no Android needed) and runs it. Usage: tools/preview/run_test.sh [gradle-lib-dir]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LIB="${1:-${GRADLE_LIB:-/opt/gradle/lib}}"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
cp_list="$(ls "$LIB"/kotlin-compiler-embeddable-*.jar "$LIB"/kotlin-stdlib-*.jar "$LIB"/kotlin-script-runtime-*.jar "$LIB"/kotlin-reflect-*.jar "$LIB"/kotlin-daemon-embeddable-*.jar "$LIB"/trove4j*.jar "$LIB"/annotations-*.jar "$LIB"/kotlinx-coroutines-core-jvm-*.jar 2>/dev/null | tr '\n' ':')"
STDLIB="$(ls "$LIB"/kotlin-stdlib-2*.jar | sed -n 1p)"
java -cp "$cp_list" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -cp "$STDLIB" -jvm-target 17 -d "$OUT" \
  "$ROOT/app/src/main/java/dev/yfeeeee/yfeecode/LivePreview.kt" "$ROOT/tools/preview/LivePreviewTest.kt"
java -cp "$OUT:$STDLIB" LivePreviewTestKt
