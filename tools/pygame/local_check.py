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
6) hot restart of pg_runner (Live Preview in PiP): a flag-file change restarts the script in the SAME process (user modules are
re-imported), a script blocked in pygame.event.wait is woken up, time.sleep(60) never answers (the app then falls back to kill + start),
a crashing script shows the error screen and the next flag change restarts it; 7) demos survive a change of the window size
(PiP / split screen) in the middle of a run;
8) with --sdl-prefix (a prefix with SDL2, SDL2_ttf, SDL2_image, SDL2_mixer built for the host): the patched meson.build configures and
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
import time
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


# Child for the hot restart check: pg_runner.run(script, log, flag) in the main thread, like PygameActivity.runPython does.
HOT_CHILD = r"""
import sys
sys.path.insert(0, sys.argv[1])
import pg_runner
sys.exit(0 if pg_runner.run(sys.argv[2], sys.argv[3], sys.argv[4]) else 1)
"""

HOT_LOOP = """import os, pygame, helper
pygame.init()
screen = pygame.display.set_mode((200, 200))
print("[%s-start] pid=%d value=%s" % (NAME, os.getpid(), helper.VALUE), flush=True)
clock = pygame.time.Clock()
while True:
    for e in pygame.event.get():
        pass
    screen.fill((10, 20, 30))
    pygame.display.flip()
    clock.tick(60)
"""
HOT_WAIT = """import os, pygame
pygame.init()
screen = pygame.display.set_mode((200, 200))
print("[W-start] pid=%d" % os.getpid(), flush=True)
while True:
    pygame.event.wait()
"""
HOT_SLEEP = """import os, time, pygame
pygame.init()
pygame.display.set_mode((200, 200))
print("[S-start] pid=%d" % os.getpid(), flush=True)
time.sleep(60)
"""
HOT_BAD = """import pygame
pygame.init()
pygame.display.set_mode((200, 200))
print(undefined_in_new_code)
"""


def _wait(cond, seconds):
    t0 = time.time()
    while time.time() - t0 < seconds:
        if cond():
            return True
        time.sleep(0.05)
    return cond()


def check_hot_restart():
    step("hot restart in the same process (flag file, ack, user modules, error screen, unresponsive script)")
    tmp = tempfile.mkdtemp(prefix="pghot-")
    proc = None
    try:
        def put(name, text):
            with open(os.path.join(tmp, name), "w", encoding="utf-8") as f:
                f.write(text)
            return os.path.join(tmp, name)

        helper = put("helper.py", "VALUE = 1\n")
        a = put("a.py", "NAME = 'A'\n" + HOT_LOOP)
        b = put("b.py", "NAME = 'B'\n" + HOT_LOOP)
        w = put("w.py", HOT_WAIT)
        sl = put("sl.py", HOT_SLEEP)
        bad = put("bad.py", HOT_BAD)
        log = os.path.join(tmp, "pg.log")
        flag = os.path.join(tmp, "restart.json")
        ack = os.path.join(tmp, "restart.ack.json")
        env = dict(os.environ, SDL_VIDEODRIVER="dummy", SDL_AUDIODRIVER="dummy", PYGAME_HIDE_SUPPORT_PROMPT="1")
        proc = subprocess.Popen([sys.executable, "-I", "-c", HOT_CHILD, ASSETS, a, log, flag], env=env,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)

        def text():
            return open(log, encoding="utf-8").read() if os.path.exists(log) else ""

        def pid_of(tag):
            for ln in text().splitlines():
                if ln.startswith("[%s-start]" % tag):
                    return ln.split("pid=")[1].split()[0]
            return None

        def last_start(tag):
            lines = [ln for ln in text().splitlines() if ln.startswith("[%s-start]" % tag)]
            return lines[-1] if lines else ""

        def request(script, token, wait_s=3.0):
            """What the app does: delete the ack, write the flag atomically, wait for the ack with the same token."""
            if os.path.exists(ack):
                os.remove(ack)
            with open(flag + ".tmp", "w", encoding="utf-8") as f:
                json.dump({"script": script, "token": token}, f)
            os.replace(flag + ".tmp", flag)

            def got():
                try:
                    with open(ack, encoding="utf-8") as f:
                        return json.load(f).get("token") == token
                except (OSError, ValueError):
                    return False
            return _wait(got, wait_s)

        ok = True

        def verdict(name, cond, extra=""):
            nonlocal ok
            print("%-52s %s" % (name, "ok" if cond else "FAIL"))
            if not cond:
                ok = False
                if extra:
                    print(extra)

        verdict("script A starts", _wait(lambda: pid_of("A") is not None, 10), text()[-600:])
        pid_a = pid_of("A")
        # 1) change of the flag file -> restart in the same process; helper.py changed on disk -> re-imported
        helper_text = "VALUE = 2\n"
        with open(helper, "w", encoding="utf-8") as f:
            f.write(helper_text)
        got = request(b, "t1")
        verdict("restart A -> B acknowledged", got, text()[-600:])
        verdict("B runs in the SAME process", _wait(lambda: pid_of("B") == pid_a, 3), text()[-600:])
        verdict("user module re-imported (helper.VALUE 1 -> 2)", "value=2" in last_start("B"), last_start("B"))
        verdict("process still alive", proc.poll() is None)
        # 2) the same token again is not a new request (no second [restart])
        n0 = text().count("[restart]")
        time.sleep(0.6)
        verdict("same flag does not restart again", text().count("[restart]") == n0)
        # 3) script blocked in pygame.event.wait: the watcher wakes it up
        verdict("restart B -> W (event loop)", request(w, "t2"), text()[-400:])
        verdict("W waits in event.wait()", _wait(lambda: pid_of("W") == pid_a, 3))
        verdict("restart W (blocked in event.wait) -> B", request(b, "t3"), text()[-400:])
        # 4) crashing new code: error screen, log, and the next flag change restarts again
        verdict("restart B -> bad script acknowledged", request(bad, "t4"), text()[-400:])
        verdict("crash is logged (NameError, [done] crashed)", _wait(lambda: "NameError" in text() and "[done] crashed" in text(), 3), text()[-600:])
        verdict("process alive on the error screen", proc.poll() is None)
        verdict("restart from the error screen -> B", request(b, "t5"), text()[-400:])
        verdict("B runs again, same process", _wait(lambda: text().count("[B-start]") >= 3 and pid_of("B") == pid_a, 3))
        # 5) script that sleeps: no answer (the app falls back to kill + start after ~3 s)
        verdict("restart B -> sleeping script", request(sl, "t6"), text()[-400:])
        verdict("sleeping script started", _wait(lambda: pid_of("S") == pid_a, 3))
        answered = request(b, "t7", wait_s=1.5)
        verdict("time.sleep(60): no answer (unresponsive)", not answered)
        verdict("process alive (the app would kill it now)", proc.poll() is None)
        return ok
    finally:
        if proc is not None and proc.poll() is None:
            proc.kill()
        if proc is not None:
            try:
                proc.communicate(timeout=5)
            except Exception:
                pass
        shutil.rmtree(tmp, ignore_errors=True)


def check_hot_early_flag():
    step("hot restart: a flag written in the launch window is not lost; the user's USEREVENT stays free")
    tmp = tempfile.mkdtemp(prefix="pghot2-")
    proc = None
    try:
        def put(name, text):
            with open(os.path.join(tmp, name), "w", encoding="utf-8") as f:
                f.write(text)
            return os.path.join(tmp, name)

        put("helper.py", "VALUE = 1\n")
        a = put("a.py", "NAME = 'A'\n" + HOT_LOOP)
        b = put("b.py", "NAME = 'B'\n" + HOT_LOOP)
        log = os.path.join(tmp, "pg.log")
        flag = os.path.join(tmp, "restart.json")
        ack = os.path.join(tmp, "restart.ack.json")
        with open(flag, "w", encoding="utf-8") as f:  # exists before pg_runner starts, as when the app edits during the launch
            json.dump({"script": b, "token": "early"}, f)
        env = dict(os.environ, SDL_VIDEODRIVER="dummy", SDL_AUDIODRIVER="dummy", PYGAME_HIDE_SUPPORT_PROMPT="1")
        proc = subprocess.Popen([sys.executable, "-I", "-c", HOT_CHILD, ASSETS, a, log, flag], env=env,
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)

        def text():
            return open(log, encoding="utf-8").read() if os.path.exists(log) else ""

        def acked():
            try:
                with open(ack, encoding="utf-8") as f:
                    d = json.load(f)
                return d.get("token") == "early" and d.get("ok") is True
            except (OSError, ValueError):
                return False
        ok1 = _wait(acked, 10)
        ok2 = _wait(lambda: "[B-start]" in text(), 5)
        print("%-52s %s" % ("early flag acknowledged (ok=true, trial window)", "ok" if ok1 else "FAIL"))
        print("%-52s %s" % ("script from the early flag runs", "ok" if ok2 else "FAIL"))
        if not (ok1 and ok2):
            print(text()[-600:])
        return ok1 and ok2
    finally:
        if proc is not None and proc.poll() is None:
            proc.kill()
        if proc is not None:
            try:
                proc.communicate(timeout=5)
            except Exception:
                pass
        shutil.rmtree(tmp, ignore_errors=True)


# Child for the resize check: a demo runs through pg_runner; at frame 30 the window is resized (what PiP / split screen do), at 50 again.
RESIZE_CHILD = r"""
import os, sys
sys.path.insert(0, sys.argv[1])
import pygame, pg_runner
frames = {"n": 0, "sizes": []}
orig_flip = pygame.display.flip
orig_set_mode = pygame.display.set_mode
def flip():
    frames["n"] += 1
    s = pygame.display.get_surface()
    if s is not None and (not frames["sizes"] or frames["sizes"][-1] != s.get_size()):
        frames["sizes"].append(s.get_size())
    if frames["n"] == 30:
        orig_set_mode((240, 420))
    elif frames["n"] == 50:
        orig_set_mode((600, 300))
    return orig_flip()
pygame.display.flip = flip
ok = pg_runner.run(sys.argv[2], sys.argv[3])
print("RESIZE ok=%s sizes=%s" % (ok, frames["sizes"]), file=sys.__stdout__)
"""


def check_resize():
    step("demos survive a window size change in the middle of a run (PiP / split screen)")
    tmp = tempfile.mkdtemp(prefix="pgresize-")
    ok = True
    try:
        for d in sorted(glob.glob(os.path.join(ASSETS, "demos", "0[1-3]_*.py"))):
            log = os.path.join(tmp, os.path.basename(d) + ".log")
            env = dict(os.environ, SDL_VIDEODRIVER="dummy", SDL_AUDIODRIVER="dummy", PYGAME_HIDE_SUPPORT_PROMPT="1", PG_FRAMES="80")
            r = subprocess.run([sys.executable, "-I", "-c", RESIZE_CHILD, ASSETS, d, log], env=env, capture_output=True, text=True, timeout=60)
            text = open(log, encoding="utf-8").read() if os.path.exists(log) else ""
            line = next((ln for ln in r.stdout.splitlines() if ln.startswith("RESIZE")), "")
            good = r.returncode == 0 and "ok=True" in line and "Traceback" not in text and "[done] exit 0" in text and "(240, 420)" in line
            print("%-24s %s  %s" % (os.path.basename(d), "ok" if good else "FAIL", line))
            if not good:
                ok = False
                print(text[-600:], r.stderr[-600:])
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    return ok


def check_gamedev():
    """pgame + games/*: tools/pygame/gamedev_check.py (unit-тесты, игры с ботом, PG_NO_MEDIA, контекст проекта)."""
    step("gamedev: pgame, игры-шаблоны, контекст проекта (gamedev_check.py)")
    r = subprocess.run([sys.executable, os.path.join(HERE, "gamedev_check.py"), "--quick"], capture_output=True, text=True, timeout=900)
    ok = r.returncode == 0
    if not ok:
        print((r.stdout + r.stderr)[-3000:])
    else:
        print("  ok: gamedev_check.py --quick")
    return ok


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--sdist", help="pygame-ce sdist: extracted folder or .tar.gz (default: download from PyPI)")
    ap.add_argument("--sdl-prefix", help="host prefix with SDL2, SDL2_ttf, SDL2_image, SDL2_mixer: also run the meson configure/build check")
    ap.add_argument("--no-patch", action="store_true", help="skip the meson.build patch check (no network)")
    ap.add_argument("--no-gamedev", action="store_true", help="skip gamedev_check.py (pgame and the game templates)")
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
    results.append(check_hot_restart())
    results.append(check_hot_early_flag())
    results.append(check_resize())
    if not a.no_gamedev:
        results.append(check_gamedev())
    print("RESULT:", "ALL OK" if all(results) else "FAILED")
    return 0 if all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
