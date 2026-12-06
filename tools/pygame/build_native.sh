#!/usr/bin/env bash
# YfeeCode pygame prototype — developer: @yfeeeee
# Builds SDL2 for Android arm64 (API 26, NDK r27c), copies its Java classes and builds libyfeepg.so.
# Used by .github/workflows/pygame-proto.yml; can be run on any Linux with the NDK:
#   ANDROID_NDK_PINNED=/path/to/ndk/27.2.12479018 tools/pygame/build_native.sh
# Result (all ignored by git):
#   pygame/sdl-java/org/libsdl/app/*.java
#   pygame/src/main/jniLibs/arm64-v8a/libSDL2.so, libyfeepg.so
#   $SDL_PREFIX (default build/pygame-native/sdl-prefix): include/SDL2 and lib/ for the pygame-ce build
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SDL_VERSION="${SDL_VERSION:-2.32.10}"
NDK="${ANDROID_NDK_PINNED:?set ANDROID_NDK_PINNED to the NDK r27c folder}"
WORK="${WORK:-$ROOT/build/pygame-native}"
SDL_PREFIX="${SDL_PREFIX:-$WORK/sdl-prefix}"
API=26
JNI_DIR="$ROOT/pygame/src/main/jniLibs/arm64-v8a"
TOOLCHAIN="$(ls -d "$NDK"/toolchains/llvm/prebuilt/* | sed -n 1p)"
READELF="$TOOLCHAIN/bin/llvm-readelf"

mkdir -p "$WORK" "$JNI_DIR"
tgz="$WORK/SDL2-$SDL_VERSION.tar.gz"
if [ ! -s "$tgz" ]; then
  curl -fsSL --retry 3 -o "$tgz" "https://github.com/libsdl-org/SDL/releases/download/release-$SDL_VERSION/SDL2-$SDL_VERSION.tar.gz"
fi
sha256sum "$tgz"
rm -rf "$WORK/SDL2-$SDL_VERSION" "$WORK/build-sdl" "$SDL_PREFIX"
tar -xzf "$tgz" -C "$WORK"
src="$WORK/SDL2-$SDL_VERSION"

# 1) SDL2 Java classes (package org.libsdl.app: its name is baked into the JNI symbols of libSDL2.so)
rm -rf "$ROOT/pygame/sdl-java"
mkdir -p "$ROOT/pygame/sdl-java/org/libsdl/app"
cp "$src"/android-project/app/src/main/java/org/libsdl/app/*.java "$ROOT/pygame/sdl-java/org/libsdl/app/"
test -s "$ROOT/pygame/sdl-java/org/libsdl/app/SDLActivity.java"

# 2) libSDL2.so: static libc++ (no clash with libc++_shared.so of the AI library), 16 KB pages
cmake -S "$src" -B "$WORK/build-sdl" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=$API -DANDROID_STL=c++_static \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TEST=OFF -DSDL_TESTS=OFF \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
  -DCMAKE_INSTALL_PREFIX="$SDL_PREFIX"
cmake --build "$WORK/build-sdl"
cmake --install "$WORK/build-sdl"
sdl_so="$(find "$SDL_PREFIX" -name 'libSDL2.so' | sed -n 1p)"
test -n "$sdl_so" || { echo "libSDL2.so was not installed"; find "$SDL_PREFIX" -name '*.so*'; exit 1; }
cp "$sdl_so" "$JNI_DIR/libSDL2.so"
# strip: the debug info of SDL is several MB
"$TOOLCHAIN/bin/llvm-strip" --strip-unneeded "$JNI_DIR/libSDL2.so"

# 3) libyfeepg.so: SDL_main -> JNI -> PygameActivity.runPython
"$TOOLCHAIN/bin/aarch64-linux-android$API-clang" -shared -fPIC -O2 -Wall \
  -I"$SDL_PREFIX/include/SDL2" -L"$SDL_PREFIX/lib" \
  -Wl,-z,max-page-size=16384 -Wl,-soname,libyfeepg.so \
  -o "$JNI_DIR/libyfeepg.so" "$ROOT/pygame/src/main/cpp/libyfeepg.c" -lSDL2 -llog
"$TOOLCHAIN/bin/llvm-strip" --strip-unneeded "$JNI_DIR/libyfeepg.so"

# 4) checks: SONAME (pygame modules will have exactly this in NEEDED), dependencies, 16 KB alignment
# grep -q on a pipe under pipefail can give SIGPIPE (141): write the output to a variable first and search in it
for l in libSDL2.so libyfeepg.so; do
  echo "== $l"
  dyn="$("$READELF" -d "$JNI_DIR/$l")"
  echo "$dyn" | grep -E 'SONAME|NEEDED' || true
  grep -q "SONAME.*\[$l\]" <<< "$dyn" || { echo "::error::unexpected SONAME of $l"; exit 1; }
  for a in $("$READELF" -lW "$JNI_DIR/$l" | awk '$1=="LOAD"{print $NF}' | sort -u); do
    [ $(( a % 16384 )) -eq 0 ] || { echo "::error::$l: LOAD alignment $a is not a multiple of 0x4000"; exit 1; }
  done
done
syms="$("$READELF" -Ws --dyn-syms "$JNI_DIR/libyfeepg.so")"
grep -q ' SDL_main$' <<< "$syms" || { echo "::error::SDL_main is not exported by libyfeepg.so"; exit 1; }
ls -l "$JNI_DIR"
echo "SDL_PREFIX=$SDL_PREFIX"
