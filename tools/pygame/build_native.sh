#!/usr/bin/env bash
# YfeeCode pygame prototype — developer: @yfeeeee
# Builds SDL2 + SDL2_ttf + SDL2_image + SDL2_mixer for Android arm64 (API 26, NDK r27c), copies the SDL2 Java classes and builds libyfeepg.so.
# Used by .github/workflows/pygame-proto.yml; can be run on any Linux with the NDK:
#   ANDROID_NDK_PINNED=/path/to/ndk/27.2.12479018 tools/pygame/build_native.sh
# Result (all ignored by git):
#   pygame/sdl-java/org/libsdl/app/*.java
#   pygame/src/main/jniLibs/arm64-v8a/libSDL2.so, libSDL2_ttf.so, libSDL2_image.so, libSDL2_mixer.so, libyfeepg.so
#   $SDL_PREFIX (default build/pygame-native/sdl-prefix): include/SDL2 and lib/ for the pygame-ce build
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
SDL_VERSION="${SDL_VERSION:-2.32.10}"
# media libraries: the same versions as the prebuilts of pygame-ce 2.5.8 (meson.build); tarballs of github.com/libsdl-org releases
SDL_TTF_VERSION="${SDL_TTF_VERSION:-2.24.0}"
SDL_TTF_SHA256="${SDL_TTF_SHA256:-0b2bf1e7b6568adbdbc9bb924643f79d9dedafe061fa1ed687d1d9ac4e453bfd}"
SDL_IMAGE_VERSION="${SDL_IMAGE_VERSION:-2.8.12}"
SDL_IMAGE_SHA256="${SDL_IMAGE_SHA256:-393f5efb50536ec13ca4f4affb69cc9966d3c3f969e6c5e701faddf9f9785381}"
SDL_MIXER_VERSION="${SDL_MIXER_VERSION:-2.8.2}"
SDL_MIXER_SHA256="${SDL_MIXER_SHA256:-938dff531d00ace2296557a6599abe6f34599e2f34f0a4a08a397e2ccac8b8f7}"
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

# 2b) SDL2_ttf / SDL2_image / SDL2_mixer into the same prefix (so that pygame-ce finds headers and libs there).
# Minimum of dependencies, nothing from outside the tarballs:
#   ttf:   vendored FreeType (static inside libSDL2_ttf.so), HarfBuzz off
#   image: stb_image backend (PNG, JPG, BMP, GIF and other built-in readers); no libpng/libjpeg/tiff/webp/avif
#   mixer: WAV, FLAC (dr_flac), MP3 (minimp3), OGG (stb_vorbis); no MIDI, MOD, opus, wavpack, fluidsynth, external players
fetch_lib() {  # name version sha256 url
  local tgz="$WORK/$1-$2.tar.gz"
  if [ ! -s "$tgz" ]; then curl -fsSL --retry 3 -o "$tgz" "$4"; fi
  echo "$3  $tgz" | sha256sum -c -
  rm -rf "$WORK/$1-$2"
  tar -xzf "$tgz" -C "$WORK"
}
build_lib() {  # name version soname-without-lib+.so, then extra cmake args
  local name="$1" ver="$2" so="$3"; shift 3
  rm -rf "$WORK/build-$name"
  cmake -S "$WORK/$name-$ver" -B "$WORK/build-$name" -G Ninja \
    -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=$API -DANDROID_STL=c++_static \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
    -DBUILD_SHARED_LIBS=ON -DCMAKE_BUILD_TYPE=Release \
    -DSDL2_DIR="$SDL_PREFIX/lib/cmake/SDL2" -DCMAKE_PREFIX_PATH="$SDL_PREFIX" -DCMAKE_FIND_ROOT_PATH="$SDL_PREFIX" \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
    -DCMAKE_INSTALL_PREFIX="$SDL_PREFIX" "$@"
  cmake --build "$WORK/build-$name"
  cmake --install "$WORK/build-$name"
  local f
  f="$(find "$SDL_PREFIX" -name "$so" | sed -n 1p)"
  test -n "$f" || { echo "::error::$so was not installed"; find "$SDL_PREFIX" -name '*.so*'; exit 1; }
  cp "$f" "$JNI_DIR/$so"
  "$TOOLCHAIN/bin/llvm-strip" --strip-unneeded "$JNI_DIR/$so"
}
fetch_lib SDL2_ttf "$SDL_TTF_VERSION" "$SDL_TTF_SHA256" "https://github.com/libsdl-org/SDL_ttf/releases/download/release-$SDL_TTF_VERSION/SDL2_ttf-$SDL_TTF_VERSION.tar.gz"
fetch_lib SDL2_image "$SDL_IMAGE_VERSION" "$SDL_IMAGE_SHA256" "https://github.com/libsdl-org/SDL_image/releases/download/release-$SDL_IMAGE_VERSION/SDL2_image-$SDL_IMAGE_VERSION.tar.gz"
fetch_lib SDL2_mixer "$SDL_MIXER_VERSION" "$SDL_MIXER_SHA256" "https://github.com/libsdl-org/SDL_mixer/releases/download/release-$SDL_MIXER_VERSION/SDL2_mixer-$SDL_MIXER_VERSION.tar.gz"
build_lib SDL2_ttf "$SDL_TTF_VERSION" libSDL2_ttf.so \
  -DSDL2TTF_VENDORED=ON -DSDL2TTF_HARFBUZZ=OFF -DSDL2TTF_SAMPLES=OFF -DSDL2TTF_INSTALL=ON
build_lib SDL2_image "$SDL_IMAGE_VERSION" libSDL2_image.so \
  -DSDL2IMAGE_VENDORED=OFF -DSDL2IMAGE_BACKEND_STB=ON -DSDL2IMAGE_DEPS_SHARED=OFF \
  -DSDL2IMAGE_SAMPLES=OFF -DSDL2IMAGE_TESTS=OFF -DSDL2IMAGE_INSTALL=ON \
  -DSDL2IMAGE_AVIF=OFF -DSDL2IMAGE_JXL=OFF -DSDL2IMAGE_TIF=OFF -DSDL2IMAGE_WEBP=OFF \
  -DSDL2IMAGE_BMP=ON -DSDL2IMAGE_GIF=ON -DSDL2IMAGE_JPG=ON -DSDL2IMAGE_PNG=ON \
  -DSDL2IMAGE_JPG_SAVE=ON -DSDL2IMAGE_PNG_SAVE=ON
build_lib SDL2_mixer "$SDL_MIXER_VERSION" libSDL2_mixer.so \
  -DSDL2MIXER_VENDORED=OFF -DSDL2MIXER_DEPS_SHARED=OFF -DSDL2MIXER_SAMPLES=OFF -DSDL2MIXER_INSTALL=ON \
  -DSDL2MIXER_MIDI=OFF -DSDL2MIXER_MOD=OFF -DSDL2MIXER_OPUS=OFF -DSDL2MIXER_WAVPACK=OFF -DSDL2MIXER_GME=OFF -DSDL2MIXER_CMD=OFF \
  -DSDL2MIXER_FLAC=ON -DSDL2MIXER_FLAC_LIBFLAC=OFF -DSDL2MIXER_FLAC_DRFLAC=ON \
  -DSDL2MIXER_MP3=ON -DSDL2MIXER_MP3_MINIMP3=ON -DSDL2MIXER_MP3_MPG123=OFF \
  -DSDL2MIXER_VORBIS=STB -DSDL2MIXER_WAVE=ON

# 3) libyfeepg.so: SDL_main -> JNI -> PygameActivity.runPython
"$TOOLCHAIN/bin/aarch64-linux-android$API-clang" -shared -fPIC -O2 -Wall \
  -I"$SDL_PREFIX/include/SDL2" -L"$SDL_PREFIX/lib" \
  -Wl,-z,max-page-size=16384 -Wl,-soname,libyfeepg.so \
  -o "$JNI_DIR/libyfeepg.so" "$ROOT/pygame/src/main/cpp/libyfeepg.c" -lSDL2 -llog
"$TOOLCHAIN/bin/llvm-strip" --strip-unneeded "$JNI_DIR/libyfeepg.so"

# 4) checks: SONAME (pygame modules will have exactly this in NEEDED), dependencies, 16 KB alignment
# grep -q on a pipe under pipefail can give SIGPIPE (141): write the output to a variable first and search in it
for l in libSDL2.so libSDL2_ttf.so libSDL2_image.so libSDL2_mixer.so libyfeepg.so; do
  echo "== $l"
  dyn="$("$READELF" -d "$JNI_DIR/$l")"
  echo "$dyn" | grep -E 'SONAME|NEEDED' || true
  grep -q "SONAME.*\[$l\]" <<< "$dyn" || { echo "::error::unexpected SONAME of $l"; exit 1; }
  for a in $("$READELF" -lW "$JNI_DIR/$l" | awk '$1=="LOAD"{print $NF}' | sort -u); do
    [ $(( a % 16384 )) -eq 0 ] || { echo "::error::$l: LOAD alignment $a is not a multiple of 0x4000"; exit 1; }
  done
done
# media libraries: the only allowed dependencies are libSDL2.so and system libs (no libc++_shared, libpng, libfreetype ...)
for l in libSDL2_ttf.so libSDL2_image.so libSDL2_mixer.so; do
  for n in $("$READELF" -d "$JNI_DIR/$l" | sed -n 's/.*NEEDED.*\[\(.*\)\]/\1/p'); do
    case "$n" in
      libSDL2.so|libc.so|libm.so|libdl.so|liblog.so|libandroid.so) ;;
      *) echo "::error::$l depends on $n (only libSDL2.so and system libs are allowed)"; exit 1 ;;
    esac
  done
done
syms="$("$READELF" -Ws --dyn-syms "$JNI_DIR/libyfeepg.so")"
grep -q ' SDL_main$' <<< "$syms" || { echo "::error::SDL_main is not exported by libyfeepg.so"; exit 1; }
ls -l "$JNI_DIR"
echo "SDL_PREFIX=$SDL_PREFIX"
