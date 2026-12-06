#!/usr/bin/env python3
# YfeeCode pygame prototype — developer: @yfeeeee
"""Patches meson.build of the pygame-ce 2.5.8 sdist (see docs/pygame/RESEARCH.md, section 1).

1) Disabled features (image/mixer/font/freetype/midi) become a real not-found dependency. In 2.5.8 the fallback
   declare_dependency() is always "found", so SDL_mixer.h etc. were still required even with -Dmixer=disabled.
   The media features (font, image, mixer) are turned on by the wheel options (-Dfont=enabled -Dimage=enabled -Dmixer=enabled): then meson
   finds SDL2_ttf, SDL2_image and SDL2_mixer (headers in <prefix>/include/SDL2, libs in <prefix>/lib) with cc.find_library, no extra patch.
   freetype and midi stay disabled (no pygame.freetype / pygame.midi). pygame/freesansbold.ttf is installed by src_py/meson.build.
2) Android: removes the error() that forbids it and, instead of the build machine's /usr and /usr/local, searches the SDL2
   install prefix given in the environment variable YFEE_SDL_PREFIX (include/, include/SDL2, lib/).

Usage: patch_pygame_meson.py <path to meson.build>. Safe to run twice (the second run does nothing)."""
import os
import sys

MARK = "# YfeeCode patch (@yfeeeee)"

ANDROID_ERROR = """    error(
        'The meson buildconfig of pygame-ce does not support android for now.',
        'However it may be added in the future',
    )"""
BASES_OLD = "    bases = ['/usr/local', '/usr', homebrew_prefix, '/opt/local']"
BASES_NEW = """    # YfeeCode patch (@yfeeeee): on android search only the SDL2 prefix from YFEE_SDL_PREFIX, never the host's /usr
    yfee_sdl_prefix = run_command(
        find_program('python3', 'python'),
        '-c',
        'import os; print(os.environ.get("YFEE_SDL_PREFIX", ""))',
        check: true,
    ).stdout().strip()
    if plat == 'android'
        bases = yfee_sdl_prefix != '' ? [yfee_sdl_prefix] : []
    else
        bases = ['/usr/local', '/usr', homebrew_prefix, '/opt/local']
    endif"""
FEATURES = [("sdl_image_dep", "image"), ("sdl_mixer_dep", "mixer"), ("sdl_ttf_dep", "font"),
            ("freetype_dep", "freetype"), ("portmidi_dep", "midi")]
ANCHOR = "portmidi_deps = [portmidi_dep]"


def patch(text):
    if MARK in text:
        return text
    for needle in (ANDROID_ERROR, BASES_OLD, ANCHOR):
        if needle not in text:
            raise SystemExit("meson.build does not match pygame-ce 2.5.8, expected text not found:\n" + needle)
    text = text.replace(ANDROID_ERROR, "    # android: patched by YfeeCode (@yfeeeee): extension modules need libpython (cross builds ignore env LDFLAGS)\n    add_project_link_arguments('-lpython3.13', language: 'c')", 1)
    text = text.replace(BASES_OLD, BASES_NEW, 1)
    fix = "\n" + MARK + ": disabled features must be not-found\n"
    for var, opt in FEATURES:
        fix += "if get_option('%s').disabled()\n    %s = dependency('', required: false)\nendif\n" % (opt, var)
    return text.replace(ANCHOR, fix + ANCHOR, 1)


def main():
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    path = sys.argv[1]
    with open(path, encoding="utf-8") as f:
        text = f.read()
    new = patch(text)
    if new == text:
        print("already patched:", path)
        return
    with open(path, "w", encoding="utf-8") as f:
        f.write(new)
    print("patched:", path)
    patch_camera(os.path.join(os.path.dirname(os.path.abspath(path)), "src_c", "meson.build"))


CAMERA_OLD = "elif plat == 'linux'\n    pg_camera_sources += 'camera_v4l2.c'"
CAMERA_NEW = "elif plat == 'linux' or plat == 'android'  # YfeeCode patch (@yfeeeee): _camera.c uses v4l2 on __linux__, android too\n    pg_camera_sources += 'camera_v4l2.c'"


def patch_camera(path):
    """_camera.c calls the v4l2_* functions on every __linux__ build (android included), but camera_v4l2.c is only compiled
    for plat == 'linux': the link of _camera fails on android. Compile camera_v4l2.c there too."""
    with open(path, encoding="utf-8") as f:
        text = f.read()
    if CAMERA_NEW in text:
        return
    if CAMERA_OLD not in text:
        raise SystemExit("src_c/meson.build does not match pygame-ce 2.5.8 (camera block not found)")
    with open(path, "w", encoding="utf-8") as f:
        f.write(text.replace(CAMERA_OLD, CAMERA_NEW, 1))
    print("patched:", path)


if __name__ == "__main__":
    main()
