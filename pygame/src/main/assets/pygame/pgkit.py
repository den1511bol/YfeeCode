# YfeeCode pygame prototype — developer: @yfeeeee
"""Small helpers for pygame demos that work WITHOUT pygame.font / mixer / image (they are not built in the prototype).

  open_screen()          fullscreen window on Android, a normal window elsewhere
  max_frames()           frame limit from env PG_FRAMES (0 = unlimited): used by tests on a desktop
  pointer_events(events) taps and mouse in one stream: ("down" | "move" | "up", x, y) in pixels
  draw_text(...)         text from a built-in 5x7 bitmap font (Latin letters, digits, punctuation; Russian shows as ?)
"""
import os
import sys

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


def text_size(text, scale=3):
    return len(text) * 6 * scale, 7 * scale


def draw_text(surface, text, pos, color=(255, 255, 255), scale=3):
    """Draws text with the bitmap font; lower case is drawn as upper case, unknown characters as ?."""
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
