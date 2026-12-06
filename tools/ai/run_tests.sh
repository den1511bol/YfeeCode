#!/usr/bin/env bash
# Pure-logic tests of the AI module (no Android): ModelLogic and Prompts/AiLogic budgets. Developer: @yfeeeee
# Needs kotlin-compiler-embeddable from the Gradle distribution (GL, default /opt/gradle/lib) and java.
set -euo pipefail
GL="${GL:-/opt/gradle/lib}"
HERE="$(cd "$(dirname "$0")" && pwd)"
S="$HERE/../../app/src/main/java/dev/yfeeeee/yfeecode"
OUT="${OUT:-/tmp/ai-tests}"
cp_of() { ls "$GL"/$1 | head -1; }
CPC="$(cp_of 'kotlin-compiler-embeddable-*.jar'):$(cp_of 'kotlin-stdlib-*.jar'):$(cp_of 'kotlin-script-runtime-*.jar'):$(cp_of 'kotlin-reflect-*.jar'):$(cp_of 'kotlin-daemon-embeddable-*.jar'):$(cp_of 'trove4j-*.jar'):$(cp_of 'kotlinx-coroutines-core-jvm-*.jar'):$(cp_of 'annotations-*.jar')"
STD="$(cp_of 'kotlin-stdlib-*.jar')"
mkdir -p /tmp/ai/g
for t in ML TM; do
  rm -rf "$OUT/$t"; mkdir -p "$OUT/$t"
done
java -cp "$CPC" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$STD" -d "$OUT/ML" "$HERE/ModelLogicTest.kt" "$S/ai/ModelLogic.kt" 2>&1 | grep -v "^warning" || true
java -cp "$OUT/ML:$STD" ModelLogicTestKt
java -cp "$CPC" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp "$STD" -d "$OUT/TM" "$HERE/PromptsTest.kt" "$S/ai/Prompts.kt" "$S/ai/AiLogic.kt" "$S/Lang.kt" 2>&1 | grep -v "^warning" || true
java -cp "$OUT/TM:$STD" PromptsTestKt | grep -c '^ok' | sed 's/^/prompt checks ok: /'
