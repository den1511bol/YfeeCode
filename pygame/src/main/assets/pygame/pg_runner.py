# YfeeCode pygame prototype — developer: @yfeeeee
"""Runs a pygame script inside the :pygame process (called from PygameActivity.runPython through Chaquopy).

Everything printed or raised goes to the log file; a crash is also shown on the game screen, so the user does not have to
open the log. Style follows runner.py (the bot runner)."""
import os
import runpy
import sys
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
    except BaseException:
        traceback.print_exc()


def run(script_path, log_path):
    w = _LogWriter(log_path)
    sys.stdout = w
    sys.stderr = w
    workdir = os.path.dirname(script_path)
    os.chdir(workdir)
    for p in (workdir, os.path.dirname(os.path.abspath(__file__))):
        if p not in sys.path:
            sys.path.insert(0, p)
    print("[run] " + os.path.basename(script_path))
    crashed = False
    try:
        import pygame

        print("[pygame] %s, SDL %s, driver %s" % (
            pygame.version.ver, ".".join(map(str, pygame.get_sdl_version())), os.environ.get("SDL_VIDEODRIVER", "default")))
        runpy.run_path(script_path, run_name="__main__")
        print("[done] exit 0")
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
    finally:
        try:
            import pygame

            pygame.quit()
        except BaseException:
            pass
    return not crashed
