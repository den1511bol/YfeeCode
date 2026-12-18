# YfeeCode pygame — developer: @yfeeeee
"""Demo 4: text. pygame.font.Font(None, size) is the default font (freesansbold.ttf: Latin and Cyrillic), pygame.font.Font(path, size)
loads a .ttf file. Tap = next sample. Without pygame.font the demo shows the bitmap font of pgkit."""
import os

import pygame

import pgkit

pygame.init()
screen = pgkit.open_screen()
W, H = screen.get_size()
clock = pygame.time.Clock()

SAMPLES = [
    "Привет, мир! Hello, world!",
    "Замок графа: 1234567890",
    "Съешь ещё этих мягких французских булок",
    "The quick brown fox jumps over the lazy dog",
]
unit = max(18, W // 14)          # base font size in pixels

# fonts: the default one, the same file by path, and a system font of Android if there is one
default_path = pgkit.default_font_path()
fonts = []   # (title, Font)
if pgkit.font_ok():
    fonts.append(("Font(None, size)", pgkit.get_font(unit)))
    if default_path:
        fonts.append(("Font(path, size)", pgkit.get_font(unit, default_path)))
    for p in ("/system/fonts/Roboto-Regular.ttf", "/system/fonts/DroidSans.ttf", "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"):
        if os.path.isfile(p):
            f = pgkit.get_font(unit, p)
            if f is not None:
                fonts.append(("Font(\"%s\")" % os.path.basename(p), f))
                break
fonts = [(t, f) for t, f in fonts if f is not None]
if fonts:
    print("[text] fonts: %s; Russian size of the first sample: %s" % (", ".join(t for t, _ in fonts), fonts[0][1].size(SAMPLES[0])))
    print("[text] ok")
else:
    print("[text] pygame.font is not available: bitmap font only")

styles = []
if fonts:
    for label, flag, col in (("Bold / Жирный", "bold", (255, 160, 160)), ("Italic / Курсив", "italic", (160, 255, 160)),
                             ("Underline / Подчёркнутый", "underline", (160, 200, 255))):
        st = pygame.font.Font(None, unit)
        getattr(st, "set_" + flag)(True)
        styles.append((label, st, col))

frames, n, running, sample, tint = pgkit.max_frames(), 0, True, 0, 0.0

while running:
    W, H = screen.get_size()  # the window can change size (PiP, split screen)
    dt = clock.tick(60) / 1000.0
    events = pygame.event.get()
    for e in events:
        if pgkit.wants_quit(e):
            running = False
    for kind, px, py in pgkit.pointer_events(events, W, H):
        if kind == "down":
            sample = (sample + 1) % len(SAMPLES)
    n += 1
    if frames and n >= frames:
        running = False
    tint += dt
    screen.fill((24, 28, 44))
    y = 12
    pgkit.draw_text(screen, "Text / Текст", (12, y), (255, 220, 120), max(2, W // 120))
    y += unit * 2
    if fonts:
        for title, f in fonts:
            lab = pgkit.get_font(max(12, unit // 2))
            screen.blit(lab.render(title, True, (140, 170, 255)), (12, y))
            y += lab.get_linesize() + 2
            line = f.render(SAMPLES[sample], True, (255, 255, 255))
            if line.get_width() > W - 24:      # long line: scale down to the screen width
                line = pygame.transform.smoothscale(line, (W - 24, max(1, line.get_height() * (W - 24) // line.get_width())))
            screen.blit(line, (12, y))
            y += line.get_height() + unit // 2
        # styles: bold, italic, underline (own Font objects: the styles are set on the object itself)
        for label, st, col in styles:
            screen.blit(st.render(label, True, col), (12, y))
            y += st.get_linesize()
        y += unit // 2
        big = pgkit.get_font(unit * 2)
        pulse = int(180 + 75 * abs(((tint * 0.5) % 2) - 1))
        screen.blit(big.render("Привет!", True, (pulse, 255 - pulse // 3, 200)), (12, y))
    else:
        pgkit.draw_text(screen, "NO PYGAME.FONT", (12, y), (255, 120, 120), max(2, W // 120))
        pgkit.draw_text(screen, "BITMAP FONT ONLY", (12, y + unit * 2), (255, 255, 255), max(2, W // 160))
    pgkit.draw_text(screen, "Tap: next sample", (12, H - unit * 2), (160, 160, 160), max(2, W // 200))
    pygame.display.flip()

pygame.quit()
