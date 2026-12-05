#!/usr/bin/env bash
# Compiles PromptDump.kt + Prompts.kt + AiLogic.kt + Lang.kt with the Kotlin compiler embedded in Gradle.
# Developer: @yfeeeee
# Usage: build_promptdump.sh   (prints the output folder; run: promptdump.sh <tasks.json> [nCtx])
# Env: GRADLE_LIB (default /opt/gradle/lib), BUILD_ROOT (default /tmp/ai)
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/../../../app/src/main/java/dev/yfeeeee/yfeecode"
GL="${GRADLE_LIB:-/opt/gradle/lib}"
OUT="${BUILD_ROOT:-/tmp/ai}/promptdump"
mkdir -p "$OUT"
cp_of() { ls "$GL"/$1 | head -1; }
CP_COMPILER="$(cp_of 'kotlin-compiler-embeddable-*.jar'):$(cp_of 'kotlin-stdlib-*.jar'):$(cp_of 'kotlin-script-runtime-*.jar'):$(cp_of 'kotlin-reflect-*.jar'):$(cp_of 'kotlin-daemon-embeddable-*.jar'):$(cp_of 'trove4j-*.jar'):$(cp_of 'kotlinx-coroutines-core-jvm-*.jar'):$(cp_of 'annotations-*.jar')"
STDLIB="$(cp_of 'kotlin-stdlib-*.jar')"
# rebuild only when a source is newer than the marker
if [ ! -f "$OUT/.built" ] || [ -n "$(find "$HERE/PromptDump.kt" "$SRC/ai/Prompts.kt" "$SRC/ai/AiLogic.kt" "$SRC/Lang.kt" -newer "$OUT/.built" 2>/dev/null)" ]; then
  java -cp "$CP_COMPILER" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
    -no-stdlib -no-reflect -cp "$STDLIB" -d "$OUT" \
    "$HERE/PromptDump.kt" "$SRC/ai/Prompts.kt" "$SRC/ai/AiLogic.kt" "$SRC/Lang.kt" >&2
  touch "$OUT/.built"
fi
cat > "$OUT/promptdump.sh" <<EOF
#!/usr/bin/env bash
exec java -cp "$OUT:$STDLIB" PromptDumpKt "\$@"
EOF
chmod +x "$OUT/promptdump.sh"
echo "$OUT/promptdump.sh"
