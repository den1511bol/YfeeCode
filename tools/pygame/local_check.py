#!/usr/bin/env python3
# YfeeCode pygame prototype — developer: @yfeeeee
"""Local check of the pygame prototype on a desktop Linux (no Android needed): SDL_VIDEODRIVER=dummy.

  pip install pygame-ce==2.5.8        (the PyPI wheel has font/image/mixer like the Android build; it has freetype/midi, the Android build has not)
  python3 tools/pygame/local_check.py [--sdist DIR_OR_TARBALL] [--no-patch] [--sdl-prefix PREFIX]

Checks: 1) syntax check (compile) of all Python files of the prototype; 2) patch_pygame_meson.py applies to the pygame-ce sdist
(downloaded from PyPI, or --sdist) and is idempotent; 3) every demo from pygame/src/main/assets/pygame/demos runs ~120 frames
through pg_runner.run() with injected taps (FINGERDOWN/MOUSEBUTTONDOWN), draws a non-uniform picture and exits cleanly;
4) a broken script ends with a traceback in the log, [done] crashed and an error screen, without hanging.
5) media demos (04_text, 05_image, 06_sound) report their marker line ([text] ok ...) and, with PG_NO_MEDIA=1 (font/image/mixer
pretend to be missing), every demo still runs to the end;
6) with --sdl-prefix (a prefix with SDL2, SDL2_ttf, SDL2_image, SDL2_mixer built for the host): the patched meson.build configures and
builds with a fake android cross file and -Dfont/-Dimage/-Dmixer=enabled -Dfreetype/-Dmidi=disabled (needs meson, ninja, gcc, cython)."""
import argparse
import glob
import json
import os
import shutil
import subprocess
import sys
import tarfile
import tempfile
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
ASSETS = os.path.join(ROOT, "pygame", "src", "main", "assets", "pygame")
SDIST_VERSION = "2.5.8"

# Runs in a child process: injects touches from a thread, runs the demo through pg_runner, samples the screen.
CHILD = r'''
import os, sys, threading, time
sys.path.insert(0, sys.argv[1])
import pygame, pg_runner
stats = {"colors": 0, "taps": 0}

def injector():
    while not (pygame.display.get_init() and pygame.display.get_surface()):
        time.sleep(0.01)
    for i in range(1, 9):
        time.sleep(0.12)
        try:
            s = pygame.display.get_surface(); w, h = s.get_size()
            pygame.event.post(pygame.event.Event(pygame.FINGERDOWN, x=0.2 + 0.08 * i, y=0.3 + 0.05 * i, dx=0, dy=0, touch_id=1, finger_id=i))
            pygame.event.post(pygame.event.Event(pygame.FINGERUP, x=0.2 + 0.08 * i, y=0.3 + 0.05 * i, dx=0, dy=0, touch_id=1, finger_id=i))
            pygame.event.post(pygame.event.Event(pygame.MOUSEBUTTONDOWN, pos=(40 * i, 60 * i), button=1, touch=False))
            stats["taps"] += 3
        except Exception:
            pass
    try:
        s = pygame.display.get_surface(); w, h = s.get_size()
        stats["colors"] = len({tuple(s.get_at((x * w // 120, y * h // 120))) for x in range(120) for y in range(120)})
    except Exception:
        pass

threading.Thread(target=injector, daemon=True).start()
ok = pg_runner.run(sys.argv[2], sys.argv[3])
sys.__stdout__.write("RESULT ok=%s colors=%s taps=%s\n" % (ok, stats["colors"], stats["taps"]))
'''


def step(name):
    print("== " + name)


def fail(msg):
    print("FAIL: " + msg)
    return False


def check_compile():
    step("syntax")
    files = glob.glob(os.path.join(ASSETS, "**", "*.py"), recursive=True) + glob.glob(os.path.join(HERE, "*.py"))
    ok = True
    for f in files:
        try:
            with open(f, encoding="utf-8") as fh:
                compile(fh.read(), f, "exec")
        except SyntaxError as e:
            ok = fail("%s: %s" % (f, e))
    print("%d files" % len(files))
    return ok


def find_sdist_dir(arg, tmp):
    if arg and os.path.isdir(arg):
        return arg
    tarball = arg
    if not tarball:
        step("download the pygame-ce %s sdist from PyPI" % SDIST_VERSION)
        try:
            meta = json.load(urllib.request.urlopen("https://pypi.org/pypi/pygame-ce/%s/json" % SDIST_VERSION, timeout=60))
            url = next(f["url"] for f in meta["urls"] if f["packagetype"] == "sdist")
            tarball = os.path.join(tmp, "pygame-ce-sdist.tar.gz")
            with urllib.request.urlopen(url, timeout=120) as r, open(tarball, "wb") as out:
                shutil.copyfileobj(r, out)
        except Exception as e:  # network, JSON, no sdist
            print("download failed:", e)
            return None
    with tarfile.open(tarball) as t:
        t.extractall(os.path.join(tmp, "src"), filter="data")
    dirs = glob.glob(os.path.join(tmp, "src", "*"))
    return dirs[0] if dirs else None


def check_patch(sdist_arg):
    step("meson.build patch on the sdist")
    tmp = tempfile.mkdtemp(prefix="pgsdist-")
    try:
        src = find_sdist_dir(sdist_arg, tmp)
        if not src or not os.path.isfile(os.path.join(src, "meson.build")):
            return fail("pygame-ce sdist not found (use --sdist DIR_OR_TARBALL)")
        work = os.path.join(tmp, "work")
        shutil.copytree(src, work)
        mb = os.path.join(work, "meson.build")
        patcher = os.path.join(HERE, "patch_pygame_meson.py")
        r = subprocess.run([sys.executable, patcher, mb], capture_output=True, text=True)
        print(r.stdout.strip() or r.stderr.strip())
        if r.returncode != 0:
            return fail("patch did not apply")
        text = open(mb, encoding="utf-8").read()
        if "does not support android" in text or "YFEE_SDL_PREFIX" not in text or "get_option('mixer').disabled()" not in text:
            return fail("patched meson.build misses expected changes")
        before = text
        subprocess.run([sys.executable, patcher, mb], check=True, capture_output=True)
        if open(mb, encoding="utf-8").read() != before:
            return fail("patch is not idempotent")
        return True
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def check_meson(sdist_arg, prefix):
    step("meson configure and build with SDL2_ttf/image/mixer (fake android cross file, host libs from %s)" % prefix)
    for tool in ("meson", "ninja", "gcc", "cython"):
        if not shutil.which(tool):
            return fail("%s not found in PATH (needed for --sdl-prefix)" % tool)
    tmp = tempfile.mkdtemp(prefix="pgmeson-")
    try:
        src = find_sdist_dir(sdist_arg, tmp)
        if not src or not os.path.isfile(os.path.join(src, "meson.build")):
            return fail("pygame-ce sdist not found (use --sdist DIR_OR_TARBALL)")
        work = os.path.join(tmp, "work")
        shutil.copytree(src, work)
        subprocess.run([sys.executable, os.path.join(HERE, "patch_pygame_meson.py"), os.path.join(work, "meson.build")], check=True,
                       capture_output=True)
        cross = os.path.join(tmp, "cross.ini")
        native = os.path.join(tmp, "native.ini")
        with open(cross, "w") as f:
            f.write("[binaries]\nc = 'gcc'\npython = '%s'\n[host_machine]\nsystem = 'android'\ncpu_family = 'x86_64'\ncpu = 'x86_64'\nendian = 'little'\n" % sys.executable)
        with open(native, "w") as f:
            f.write("[binaries]\nc = 'gcc'\ncython = '%s'\n" % shutil.which("cython"))
        env = dict(os.environ, YFEE_SDL_PREFIX=os.path.abspath(prefix))
        build = os.path.join(tmp, "build")
        r = subprocess.run(["meson", "setup", build, work, "--cross-file", cross, "--native-file", native, "-Dimage=enabled", "-Dmixer=enabled",
                            "-Dfont=enabled", "-Dfreetype=disabled", "-Dmidi=disabled", "-Dstripped=true"], env=env, capture_output=True, text=True)
        if r.returncode != 0:
            return fail("meson setup:\n" + (r.stdout + r.stderr)[-1500:])
        r = subprocess.run(["ninja", "-C", build], env=env, capture_output=True, text=True)
        if r.returncode != 0:
            return fail("ninja:\n" + (r.stdout + r.stderr)[-1500:])
        sos = {os.path.basename(p).split(".")[0] for p in glob.glob(os.path.join(build, "src_c", "*.so"))}
        want = {"font", "imageext", "mixer", "mixer_music"}
        print("modules:", ", ".join(sorted(sos & (want | {"_freetype", "pypm"}))))
        if not want <= sos or "_freetype" in sos or "pypm" in sos:
            return fail("unexpected set of modules: missing %s, unwanted %s" % (sorted(want - sos), sorted(sos & {"_freetype", "pypm"})))
        return True
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def run_child(script, log, extra_env=None):
    env = dict(os.environ, SDL_VIDEODRIVER="dummy", SDL_AUDIODRIVER="dummy", PYGAME_HIDE_SUPPORT_PROMPT="1")
    env.update(extra_env or {})
    return subprocess.run([sys.executable, "-I", "-c", CHILD, ASSETS, script, log], env=env, capture_output=True,
                          text=True, timeout=60)


# marker line that a media demo prints to the log when its media module works
MEDIA_MARKERS = {"04_text.py": "[text] ok", "05_image.py": "[image] ok", "06_sound.py": "[sound] ok"}


def media_available():
    """pygame.font, pygame.image (extended: PNG/JPG) and pygame.mixer can be used in this Python."""
    code = ("import os; os.environ['SDL_VIDEODRIVER']='dummy'; os.environ['SDL_AUDIODRIVER']='dummy'; import pygame, pygame.font, pygame.image, pygame.mixer;"
            "pygame.font.init(); assert pygame.image.get_extended(); pygame.mixer.init()")
    r = subprocess.run([sys.executable, "-I", "-c", code], capture_output=True, text=True,
                       env=dict(os.environ, PYGAME_HIDE_SUPPORT_PROMPT="1"))
    return r.returncode == 0


def check_demos():
    step("demos (dummy video driver, 120 frames, injected taps)")
    ok = True
    has_media = media_available()
    if not has_media:
        print("note: this pygame has no font/image/mixer, media markers are not checked")
    tmp = tempfile.mkdtemp(prefix="pgdemo-")
    try:
        demos = sorted(glob.glob(os.path.join(ASSETS, "demos", "*.py")))
        if not demos:
            return fail("no demos found")
        for d in demos:
            log = os.path.join(tmp, os.path.basename(d) + ".log")
            r = run_child(d, log, {"PG_FRAMES": "120"})
            text = open(log, encoding="utf-8").read() if os.path.exists(log) else ""
            res = [ln for ln in r.stdout.splitlines() if ln.startswith("RESULT")]
            good = r.returncode == 0 and "[done] exit 0" in text and "Traceback" not in text and res and "ok=True" in res[0]
            colors = int(res[0].split("colors=")[1].split()[0]) if res else 0
            if good and colors < 2:
                good = False
                text += "\n(picture is uniform: nothing drawn)"
            marker = MEDIA_MARKERS.get(os.path.basename(d))
            if good and marker and has_media and marker not in text:
                good = False
                text += "\n(marker %r not found in the log)" % marker
            print("%-24s %s  %s" % (os.path.basename(d), "ok" if good else "FAIL", res[0] if res else ""))
            if not good:
                ok = False
                print(text[-800:], r.stderr[-800:])
            # the same demo when font / image / mixer are "missing": it must still run to the end
            log2 = log + ".nomedia"
            r2 = run_child(d, log2, {"PG_FRAMES": "40", "PG_NO_MEDIA": "1"})
            text2 = open(log2, encoding="utf-8").read() if os.path.exists(log2) else ""
            good2 = r2.returncode == 0 and "[done] exit 0" in text2 and "Traceback" not in text2
            print("%-24s %s  (PG_NO_MEDIA=1)" % (os.path.basename(d), "ok" if good2 else "FAIL"))
            if not good2:
                ok = False
                print(text2[-800:], r2.stderr[-800:])
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    return ok


def check_crash():
    step("crash handling (log + error screen)")
    tmp = tempfile.mkdtemp(prefix="pgcrash-")
    try:
        script = os.path.join(tmp, "bad.py")
        with open(script, "w", encoding="utf-8") as f:
            f.write("import pygame\npygame.init()\nscreen = pygame.display.set_mode((300, 300))\nprint(undefined_name)\n")
        log = os.path.join(tmp, "bad.log")
        r = run_child(script, log, {"PG_ERR_SECONDS": "1"})
        text = open(log, encoding="utf-8").read()
        good = (r.returncode == 0 and "Traceback" in text and "NameError" in text and "[done] crashed" in text
                and "[подсказка]" in text)
        print("crash log:", "ok" if good else "FAIL")
        if not good:
            print(text[-800:], r.stderr[-800:])
        return good
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--sdist", help="pygame-ce sdist: extracted folder or .tar.gz (default: download from PyPI)")
    ap.add_argument("--sdl-prefix", help="host prefix with SDL2, SDL2_ttf, SDL2_image, SDL2_mixer: also run the meson configure/build check")
    ap.add_argument("--no-patch", action="store_true", help="skip the meson.build patch check (no network)")
    a = ap.parse_args()
    try:
        import pygame  # noqa: F401
    except ImportError:
        print("pygame-ce is not installed: pip install pygame-ce==%s" % SDIST_VERSION)
        return 2
    results = [check_compile()]
    if not a.no_patch:
        results.append(check_patch(a.sdist))
    if a.sdl_prefix:
        results.append(check_meson(a.sdist, a.sdl_prefix))
    results.append(check_demos())
    results.append(check_crash())
    print("RESULT:", "ALL OK" if all(results) else "FAILED")
    return 0 if all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
