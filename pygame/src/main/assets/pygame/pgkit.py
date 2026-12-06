# YfeeCode pygame prototype — developer: @yfeeeee
"""Small helpers for pygame demos. The native build has pygame.font (SDL_ttf), pygame.image (SDL_image, stb: PNG/JPG/BMP/GIF) and
pygame.mixer (SDL_mixer: WAV/OGG/MP3/FLAC); it has NO pygame.freetype, pygame.midi and numpy. Every helper degrades gracefully, so a demo
keeps working when a media module is missing (set env PG_NO_MEDIA=1 to test that on a desktop).

  open_screen()          fullscreen window on Android, a normal window elsewhere
  max_frames()           frame limit from env PG_FRAMES (0 = unlimited): used by tests on a desktop
  pointer_events(events) taps and mouse in one stream: ("down" | "move" | "up", x, y) in pixels
  draw_text(...)         text: real font (pygame.font, Russian works) when available, else the built-in 5x7 bitmap font (Latin only)
  font_ok(), get_font(size, path=None), default_font_path()   pygame.font helpers (Font objects are cached)
  image_ok(), media_path(name)                                pygame.image availability, files from the media folder next to pgkit.py
  audio_ok(), tone_sound(freq, ms), wav_bytes(freq, ms)       pygame.mixer without numpy: WAV built in memory
"""
import io
import math
import os
import struct
import sys
import wave

import pygame

# classic 5x7 font, ASCII 32..90 (space .. Z): 5 columns per glyph (hex), bit 0 = top row
_COLS = [
    "0000000000", "00005F0000", "0007000700", "147F147F14", "242A7F2A12", "2313086462", "3649562050", "0008070300",
    "001C224100", "0041221C00", "2A1C7F1C2A", "08083E0808", "0080703000", "0808080808", "0000606000", "2010080402",
    "3E5149453E", "00427F4000", "7249494946", "2141494D33", "1814127F10", "2745454539", "3C4A494931", "4121110907",
    "3649494936", "464949291E", "0000140000", "0040340000", "0008142241", "1414141414", "0041221408", "0201590906",
    "3E415D594E", "7C1211127C", "7F49494936", "3E41414122", "7F4141413E", "7F49494941", "7F09090901", "3E41415173",
    "7F0808087F", "00417F4100", "2040413F01", "7F08142241", "7F40404040", "7F021C027F", "7F0408107F", "3E4141413E",
    "7F09090906", "3E4151215E", "7F09192946", "2649494932", "03017F0103", "3F4040403F", "1F2040201F", "3F4038403F",
    "6314081463", "0304780403", "6159494D43",
]
GLYPHS = {chr(32 + i): bytes.fromhex(h) for i, h in enumerate(_COLS)}


def on_android():
    return hasattr(sys, "getandroidapilevel")


def open_screen(desktop_size=(480, 800)):
    """Window for the demo. On Android the window is always fullscreen (size 0,0 = native resolution)."""
    pygame.display.init()
    if on_android() and os.environ.get("SDL_VIDEODRIVER") != "dummy":
        return pygame.display.set_mode((0, 0), pygame.FULLSCREEN)
    return pygame.display.set_mode(desktop_size)


def max_frames():
    try:
        return int(os.environ.get("PG_FRAMES", "0"))
    except ValueError:
        return 0


def pointer_events(events, width, height):
    """Yields ("down" | "move" | "up", x, y) from finger events and (non-touch) mouse events.
    On Android SDL also turns every touch into mouse events (event.touch is True): those are skipped to avoid doubles."""
    for e in events:
        t = e.type
        if t == pygame.FINGERDOWN:
            yield "down", int(e.x * width), int(e.y * height)
        elif t == pygame.FINGERMOTION:
            yield "move", int(e.x * width), int(e.y * height)
        elif t == pygame.FINGERUP:
            yield "up", int(e.x * width), int(e.y * height)
        elif t == pygame.MOUSEBUTTONDOWN and not getattr(e, "touch", False):
            yield "down", e.pos[0], e.pos[1]
        elif t == pygame.MOUSEMOTION and not getattr(e, "touch", False) and e.buttons[0]:
            yield "move", e.pos[0], e.pos[1]
        elif t == pygame.MOUSEBUTTONUP and not getattr(e, "touch", False):
            yield "up", e.pos[0], e.pos[1]


def wants_quit(e):
    """Window closed (also sent when the user presses Back on Android) or Escape / Back key."""
    return e.type == pygame.QUIT or (e.type == pygame.KEYDOWN and e.key in (pygame.K_ESCAPE, getattr(pygame, "K_AC_BACK", -1)))


def media_disabled():
    """PG_NO_MEDIA=1 pretends that font, image and mixer are missing (tests of the fallbacks on a desktop)."""
    return os.environ.get("PG_NO_MEDIA", "") not in ("", "0")


_font_state = {"ok": None}
_fonts = {}


def font_ok():
    """True when pygame.font can be used (initialised on the first call)."""
    if media_disabled():
        return False
    if _font_state["ok"] is None:
        try:
            import pygame.font

            pygame.font.init()
            _font_state["ok"] = bool(pygame.font.get_init())
        except Exception:
            _font_state["ok"] = False
    return _font_state["ok"]


def default_font_path():
    """File of the font that pygame.font.Font(None) uses (freesansbold.ttf, it has Latin and Cyrillic), or None."""
    p = os.path.join(os.path.dirname(os.path.abspath(pygame.__file__)), "freesansbold.ttf")
    return p if os.path.isfile(p) else None


def get_font(size, path=None, bold=False):
    """pygame.font.Font(path or None, size) from a cache; None when pygame.font is missing or the file cannot be opened."""
    if not font_ok():
        return None
    key = (path, int(size), bold)
    if key not in _fonts:
        try:
            f = pygame.font.Font(path, max(6, int(size)))
            if bold:
                f.set_bold(True)
        except Exception:
            f = None
        _fonts[key] = f
    return _fonts[key]


def image_ok():
    """True when pygame.image can load and save PNG/JPG (SDL_image is built in)."""
    if media_disabled():
        return False
    try:
        import pygame.image

        return bool(pygame.image.get_extended())
    except Exception:
        return False


def media_path(name):
    """Path of a file from the media folder (filesDir/pygame/media on the phone)."""
    return os.path.join(os.path.dirname(os.path.abspath(__file__)), "media", name)


_audio_state = {"ok": None}


def audio_ok():
    """True when the mixer is initialised (22050 Hz, 16 bit, mono). False when there is no audio device: never raises."""
    if media_disabled():
        return False
    if _audio_state["ok"] is None:
        try:
            import pygame.mixer

            if not pygame.mixer.get_init():
                pygame.mixer.pre_init(22050, -16, 1, 512)
                pygame.mixer.init()
            _audio_state["ok"] = bool(pygame.mixer.get_init())
        except Exception as e:
            print("[audio] mixer is not available: %s" % (e,))
            _audio_state["ok"] = False
    return _audio_state["ok"]


def wav_bytes(freq, ms=250, volume=0.5, rate=22050):
    """A sine tone (with a short fade in/out) as the bytes of a mono 16-bit WAV file. No numpy needed."""
    n = int(rate * ms / 1000)
    fade = max(1, min(n // 4, int(rate * 0.01)))
    amp = int(32767 * max(0.0, min(1.0, volume)))
    frames = bytearray()
    for i in range(n):
        env = min(1.0, i / fade, (n - 1 - i) / fade)
        frames += struct.pack("<h", int(amp * env * math.sin(2 * math.pi * freq * i / rate)))
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(bytes(frames))
    return buf.getvalue()


def tone_sound(freq, ms=250, volume=0.5):
    """pygame.mixer.Sound with a sine tone, or None when audio is unavailable."""
    if not audio_ok():
        return None
    try:
        return pygame.mixer.Sound(file=io.BytesIO(wav_bytes(freq, ms, volume)))
    except Exception as e:
        print("[audio] cannot create the sound: %s" % (e,))
        return None


def _px(scale):
    """Font height in pixels for a text `scale` (scale 1 = the 7 px high bitmap font, a line takes 9 * scale)."""
    return 8 * scale


def text_size(text, scale=3):
    f = get_font(_px(scale))
    if f is not None:
        return f.size(str(text))
    return len(text) * 6 * scale, 7 * scale


def draw_text(surface, text, pos, color=(255, 255, 255), scale=3, bitmap=False):
    """Draws text. With pygame.font: the real font (any language the font has, Russian included); otherwise (or bitmap=True)
    the 5x7 bitmap font: lower case is drawn as upper case, unknown characters as ?."""
    f = None if bitmap else get_font(_px(scale))
    if f is not None:
        try:
            surface.blit(f.render(str(text), True, color), pos)
            return
        except Exception:
            pass  # a font error must not kill the demo: fall back to the bitmap font
    x, y = pos
    for ch in text.upper():
        g = GLYPHS.get(ch) or GLYPHS["?"]
        for cx, col in enumerate(g):
            for cy in range(7):
                if col >> cy & 1:
                    surface.fill(color, (x + cx * scale, y + cy * scale, scale, scale))
        x += 6 * scale


def wrap(text, chars):
    """Splits text into lines of at most `chars` characters."""
    out = []
    for raw in str(text).splitlines() or [""]:
        while len(raw) > chars:
            out.append(raw[:chars])
            raw = raw[chars:]
        out.append(raw)
    return out
