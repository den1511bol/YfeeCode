# YfeeCode pygame prototype — developer: @yfeeeee
"""Runs a pygame script inside the :pygame process (called from PygameActivity.runPython through Chaquopy).

Everything printed or raised goes to the log file; a crash is also shown on the game screen, so the user does not have to
open the log. Style follows runner.py (the bot runner).

Hot restart (Live Preview in a PiP window, run(script, log, flag_path)): the main app writes the flag file (restart.json:
{"script": path, "token": ...}, atomically through rename). A watcher thread polls it every ~200 ms and marks a restart as pending;
wrappers around pygame.event.get/poll/pump/wait, pygame.display.flip/update and pygame.time.wait/delay raise PgRestart (a
BaseException) in the thread that runs the script. run() catches it, quits pygame, forgets the user modules and starts the new script
again in the same thread and the same process (the SDL window is created again by the script's pygame.display.set_mode), then writes
restart.ack.json with the token. A script that does not call those functions (time.sleep, a long calculation) never answers: the
main app waits ~3 s and then kills the process and starts a new one (the hard path)."""
import importlib
import json
import os
import runpy
import sys
import threading
import time
import traceback


class _LogWriter:
    def __init__(self, path):
        self.f = open(path, "a", encoding="utf-8", buffering=1)

    def write(self, s):
        self.f.write(s)
        self.f.flush()
        return len(s)

    def flush(self):
        self.f.flush()

    def isatty(self):
        return False


def _hint(e):
    """Short Russian hint for the most common pygame errors."""
    msg = str(e)
    low = msg.lower()
    if isinstance(e, ModuleNotFoundError) and getattr(e, "name", "") == "pygame":
        return "pygame-ce не найден: приложение собрано без колеса pygame."
    name = getattr(e, "name", "") or ""
    if isinstance(e, ModuleNotFoundError) and (name in ("numpy", "pygame.freetype", "pygame.midi", "pygame._freetype") or "freetype" in low or "midi" in low):
        return "В этой сборке нет numpy, pygame.freetype и pygame.midi. Есть pygame.font (шрифты), image (картинки) и mixer (звук)."
    if "font" in low and ("not available" in low or "missingmodule" in low or "no module named" in low):
        return "pygame.font недоступен: рисуй текст через pgkit.draw_text (запасной битмап-шрифт) и проверяй pgkit.font_ok()."
    if "mixer" in low and ("not initialized" in low or "no such device" in low or "unable to open" in low or "audio" in low):
        return "Нет звука: вызови pygame.mixer.init() или pgkit.audio_ok() и не падай, если звука нет."
    if "video system not initialized" in low or "display surface quit" in low:
        return "Окно закрыто или не создано: вызови pygame.display.set_mode (pgkit.open_screen) до рисования."
    if isinstance(e, ModuleNotFoundError):
        return "Нет модуля «%s»." % (getattr(e, "name", None) or msg)
    if isinstance(e, SyntaxError):
        return "Синтаксическая ошибка: проверь строку %s." % (e.lineno,)
    if isinstance(e, NameError):
        return "Имя не определено: опечатка или нет import. " + msg
    return ""


class PgRestart(BaseException):
    """Raised inside the script thread when a newer version of the script is waiting. A BaseException on purpose: a script's
    `except Exception` must not swallow it (a bare `except:` may; the restart stays pending and is raised again at the next call)."""


class _Hot:
    """Flag-file watcher and the pending-restart state (one per process)."""

    POLL = 0.2

    def __init__(self, flag_path):
        self.flag = flag_path
        self.ack = os.path.join(os.path.dirname(flag_path), "restart.ack.json")
        self.pending = None  # dict {"script", "token"} or None; set by the watcher, cleared by the script thread (under self.lock)
        self.tid = None  # ident of the thread that runs the script: only it gets PgRestart
        self.stop = threading.Event()
        self.lock = threading.Lock()  # guards pending (watcher writes, script thread reads and clears)
        self.wake = None  # event type that wakes up event.wait(): a custom one, USEREVENT stays free for the user's script
        # the app deletes the flag before a hard start, so a flag that is already there was written during the launch window (Python was
        # not ready yet): it is a real restart request and is taken as pending at once (the script from it replaces the launch script)
        d = self.read()
        self.seen = d.get("token") if d else None
        self.pending = d
        self.wrapped = False

    def read(self):
        try:
            with open(self.flag, encoding="utf-8") as f:
                d = json.load(f)
            return d if isinstance(d, dict) and d.get("token") else None
        except (OSError, ValueError):
            return None

    def start(self):
        self.tid = threading.get_ident()
        try:
            import pygame

            self.wake = pygame.event.custom_type()
        except BaseException:
            self.wake = None
        t = threading.Thread(target=self._watch, name="pg-restart-watch", daemon=True)
        t.start()

    def _watch(self):
        while not self.stop.wait(self.POLL):
            d = self.read()
            if d and d.get("token") != self.seen:
                with self.lock:
                    self.seen = d.get("token")
                    self.pending = d
                try:  # wakes up pygame.event.wait() (and a blocked event.get loop) so that the wrapper can raise
                    import pygame

                    if self.wake is not None:
                        pygame.event.post(pygame.event.Event(self.wake))
                except BaseException:
                    pass

    def take(self):
        """Atomically reads and clears the pending request."""
        with self.lock:
            d, self.pending = self.pending, None
        return d

    def check(self):
        p = self.pending
        if p is not None and threading.get_ident() == self.tid:
            raise PgRestart(p.get("token"))

    def write_ack(self, token, ok):
        tmp = self.ack + ".tmp"
        try:
            with open(tmp, "w", encoding="utf-8") as f:
                json.dump({"token": token, "ok": bool(ok)}, f)
            os.replace(tmp, self.ack)
        except OSError:
            traceback.print_exc()

    def install(self):
        """Wraps the pygame calls that a game loop makes every frame (once per process)."""
        if self.wrapped:
            return
        import pygame

        hot = self

        def wrap(mod, name):
            orig = getattr(mod, name, None)
            if orig is None or getattr(orig, "_pg_hot", False):
                return

            def f(*a, **k):
                if hot.pending is not None:
                    hot.check()
                r = orig(*a, **k)
                if hot.pending is not None:
                    hot.check()
                return r

            f._pg_hot = True
            f.__name__ = name
            f.__doc__ = getattr(orig, "__doc__", None)
            try:
                setattr(mod, name, f)
            except (AttributeError, TypeError):
                pass

        for mod, names in ((pygame.event, ("get", "poll", "pump", "wait")), (pygame.display, ("flip", "update")),
                           (pygame.time, ("wait", "delay"))):
            for n in names:
                wrap(mod, n)
        self.wrapped = True


def _forget_user_modules(workdirs):
    """Drops the modules of the user's project (files under the script folders), pgkit and pgame (their font/image/sound caches hold dead
    objects after pygame.quit) from sys.modules, so the new run imports fresh code. Infrastructure (pygame, pg_runner) stays."""
    keep = ("pygame", "pg_runner", "__main__", "syntax_check")
    for name, mod in list(sys.modules.items()):
        if name.split(".")[0] in keep:
            continue
        f = getattr(mod, "__file__", None)
        if name in ("pgkit", "pgame") or (f and any(os.path.abspath(f).startswith(d + os.sep) for d in workdirs)):
            sys.modules.pop(name, None)


def _enter_project(script_path):
    """Project context of a script: cwd, sys.path[0] and PG_PROJECT_DIR (read by pgame for assets/ and .save.json) = the script folder,
    so a multi-file project (import of its own modules, assets/ next to the script) works like on a desktop."""
    d = os.path.dirname(os.path.abspath(script_path))
    os.chdir(d)
    os.environ["PG_PROJECT_DIR"] = d
    if d in sys.path:
        sys.path.remove(d)
    sys.path.insert(0, d)
    here = os.path.dirname(os.path.abspath(__file__))  # pgkit / pgame live here: they stay importable, but after the project folder
    if here not in sys.path:
        sys.path.append(here)
    return d


def _hot_restart(hot, old_script):
    """Called in the script thread after PgRestart: closes the old run and prepares the new one. Returns (script path, healthy)."""
    d = hot.take() or {}  # a newer flag arriving from now on stays pending and restarts again at the next call
    token = d.get("token")
    script = d.get("script") or old_script
    print("[restart] " + os.path.basename(script))
    try:
        import pygame

        for fn in (pygame.mixer.quit, pygame.quit):
            try:
                fn()
            except BaseException:
                pass
        importlib.invalidate_caches()  # a module file created or changed a moment ago must be seen
        workdirs = {os.path.dirname(os.path.abspath(old_script)), os.path.dirname(os.path.abspath(script))}
        _forget_user_modules(workdirs)
        _enter_project(script)
        # the video system must come up again in this process (SDL window of the activity); if not, the app falls back to a hard restart
        pygame.display.init()
        # a trial window + one frame: display.init() alone can succeed while the SDL window of the activity is gone (then the script's
        # own set_mode would fail and nobody would notice); the script creates its window again right after
        if os.environ.get("SDL_VIDEODRIVER") != "dummy" and hasattr(sys, "getandroidapilevel"):
            pygame.display.set_mode((0, 0), pygame.FULLSCREEN)
        else:
            pygame.display.set_mode((64, 64))
        pygame.display.flip()
        healthy = True
    except BaseException:
        traceback.print_exc()
        healthy = False
    hot.write_ack(token, healthy)
    return script, healthy


def _error_screen(lines):
    """Shows the crash text on the game screen (red background) until the user taps / presses a key / closes the window.
    Never raises: if pygame itself is broken, the log is all we have."""
    try:
        import pygame
        import pgkit

        if not pygame.display.get_init() or pygame.display.get_surface() is None:
            pygame.display.init()
            if pgkit.on_android() and os.environ.get("SDL_VIDEODRIVER") != "dummy":
                pygame.display.set_mode((0, 0), pygame.FULLSCREEN)
            else:
                pygame.display.set_mode((480, 800))
        screen = pygame.display.get_surface()
        w, h = screen.get_size()
        scale = max(2, w // 200)
        chars = max(10, (w - 20) // (6 * scale))
        shown = []
        for ln in lines:
            shown.extend(pgkit.wrap(ln, chars))
        rows = max(1, (h - 40) // (9 * scale))
        shown = shown[-rows:]
        limit = float(os.environ.get("PG_ERR_SECONDS", "0") or 0)  # tests only: 0 = wait for the user
        t0 = time.time()
        clock = pygame.time.Clock()
        while True:
            screen.fill((70, 12, 12))
            pgkit.draw_text(screen, "ERROR", (10, 10), (255, 200, 200), scale + 1)
            y = 20 + 8 * (scale + 1)
            for ln in shown:
                pgkit.draw_text(screen, ln, (10, y), (255, 255, 255), scale)
                y += 9 * scale
            pygame.display.flip()
            for e in pygame.event.get():
                if pgkit.wants_quit(e):
                    return
                if time.time() - t0 > 1.0 and e.type in (pygame.KEYDOWN, pygame.FINGERDOWN, pygame.MOUSEBUTTONDOWN):
                    return
            if limit and time.time() - t0 > limit:
                return
            clock.tick(30)
    except PgRestart:
        raise  # a new version of the script arrived while the error was shown
    except BaseException:
        traceback.print_exc()


def _run_once(script_path):
    """One run of the script. True = ended or crashed normally handled; raises PgRestart when a hot restart is requested."""
    crashed = False
    print("[run] " + os.path.basename(script_path))
    try:
        import pygame

        print("[pygame] %s, SDL %s, driver %s" % (
            pygame.version.ver, ".".join(map(str, pygame.get_sdl_version())), os.environ.get("SDL_VIDEODRIVER", "default")))
        runpy.run_path(script_path, run_name="__main__")
        print("[done] exit 0")
    except PgRestart:
        raise
    except SystemExit as e:
        print("[done] exit %s" % (e.code,))
    except BaseException as e:
        crashed = True
        traceback.print_exc()
        hint = ""
        try:
            hint = _hint(e)
            if hint:
                print("[подсказка] " + hint)
        except Exception:
            pass
        print("[done] crashed")
        last = traceback.format_exception_only(type(e), e)[-1].strip()
        tb = traceback.extract_tb(e.__traceback__)
        where = "%s:%s" % (os.path.basename(tb[-1].filename), tb[-1].lineno) if tb else ""
        _error_screen([os.path.basename(script_path), where, last])
    return not crashed


def run(script_path, log_path, flag_path=None):
    """Runs the script; with flag_path also restarts it in place when the flag file changes (see the module doc)."""
    w = _LogWriter(log_path)
    sys.stdout = w
    sys.stderr = w
    _enter_project(script_path)
    hot = None
    ok = True
    if flag_path:
        # no .pyc of the user's modules: an edit of the same size within the same second would load the stale bytecode after a hot restart
        sys.dont_write_bytecode = True
    try:
        if flag_path:
            try:
                hot = _Hot(flag_path)
                hot.install()
                hot.start()
            except BaseException:
                traceback.print_exc()
                if hot is not None:
                    hot.stop.set()  # a half-started watcher must not outlive a failed setup; hard path stays available
                hot = None
        while True:
            try:
                ok = _run_once(script_path)
                break
            except PgRestart:
                script_path, healthy = _hot_restart(hot, script_path)
                if not healthy:
                    ok = False
                    break
    finally:
        if hot is not None:
            hot.stop.set()
        try:
            import pygame

            pygame.quit()
        except BaseException:
            pass
    return ok
