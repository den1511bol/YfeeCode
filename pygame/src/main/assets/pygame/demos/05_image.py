# YfeeCode pygame — developer: @yfeeeee
"""Demo 5: images. Draws a picture on pygame.Surface, saves it with pygame.image.save (PNG, JPG, BMP), loads it back with
pygame.image.load and also loads the PNG from the media folder. Tap = spin the sprite and change its size."""
import math
import os
import tempfile

import pygame

import pgkit

pygame.init()
screen = pgkit.open_screen()
W, H = screen.get_size()
clock = pygame.time.Clock()
ok = pgkit.image_ok()


def make_picture(size):
    """A gradient with circles, drawn only with pygame.draw (works without SDL_image)."""
    s = pygame.Surface((size, size))
    for yy in range(size):
        k = yy / size
        pygame.draw.line(s, (int(30 + 200 * k), int(60 + 100 * (1 - k)), int(200 - 120 * k)), (0, yy), (size, yy))
    for i in range(5):
        a = i * 2 * math.pi / 5
        pygame.draw.circle(s, (255, 230 - i * 30, 80 + i * 30), (size // 2 + int(size * 0.28 * math.cos(a)), size // 2 + int(size * 0.28 * math.sin(a))), size // 8)
    pygame.draw.circle(s, (255, 255, 255), (size // 2, size // 2), size // 6, 4)
    return s


picture = make_picture(160)
saved = {}        # format -> (path, size in bytes, size after loading)
sprite = None
if ok:
    folder = tempfile.gettempdir()
    for ext in ("png", "jpg", "bmp"):
        path = os.path.join(folder, "pg_demo_picture." + ext)
        try:
            pygame.image.save(picture, path)
            back = pygame.image.load(path)
            saved[ext] = (path, os.path.getsize(path), back.get_size())
        except Exception as e:  # keep the demo alive and show what failed
            saved[ext] = (path, -1, str(e)[:40])
    try:
        sprite = pygame.image.load(pgkit.media_path("gem.png"))
        sprite = sprite.convert_alpha() if pygame.display.get_surface() else sprite
    except Exception as e:
        print("[image] cannot load media/gem.png: %s" % (e,))
    print("[image] saved: %s" % ", ".join("%s=%s bytes -> %s" % (k, v[1], v[2]) for k, v in saved.items()))
    if saved.get("png", ("", -1))[1] > 0 and sprite is not None:
        print("[image] ok sprite %s" % (sprite.get_size(),))
else:
    print("[image] pygame.image is not available: only pygame.Surface drawing")

frames, n, running = pgkit.max_frames(), 0, True
angle, spin, zoom = 0.0, 60.0, 1.0
unit = max(14, W // 28)

while running:
    W, H = screen.get_size()  # the window can change size (PiP, split screen)
    dt = clock.tick(60) / 1000.0
    events = pygame.event.get()
    for e in events:
        if pgkit.wants_quit(e):
            running = False
    for kind, px, py in pgkit.pointer_events(events, W, H):
        if kind == "down":
            spin = -spin * 1.4 if abs(spin) < 400 else 60.0
            zoom = 1.0 if zoom > 1.8 else zoom + 0.4
    n += 1
    if frames and n >= frames:
        running = False
    angle += spin * dt
    screen.fill((28, 24, 40))
    pgkit.draw_text(screen, "Image / Картинка", (12, 10), (255, 220, 120), max(2, W // 120))
    pic = pygame.transform.smoothscale(picture, (W // 3, W // 3))
    screen.blit(pic, (12, unit * 4))
    pgkit.draw_text(screen, "Surface", (12, unit * 4 + W // 3 + 6), (200, 200, 200), max(2, W // 200))
    if sprite is not None:
        rot = pygame.transform.rotozoom(sprite, angle, zoom * (W / 3) / sprite.get_width())
        screen.blit(rot, rot.get_rect(center=(W * 2 // 3 + W // 6 - 12, unit * 4 + W // 6)))
        pgkit.draw_text(screen, "PNG: media/gem.png", (W // 3 + 24, unit * 4 + W // 3 + 6), (200, 200, 200), max(2, W // 200))
    y = unit * 4 + W // 3 + unit * 3
    if ok:
        for k, v in saved.items():
            line = "%s: %s B, %s" % (k.upper(), v[1], v[2])
            pgkit.draw_text(screen, line, (12, y), (160, 255, 190) if v[1] > 0 else (255, 140, 140), max(2, W // 200))
            y += unit * 2
    else:
        pgkit.draw_text(screen, "NO PYGAME.IMAGE", (12, y), (255, 120, 120), max(2, W // 160))
    pgkit.draw_text(screen, "Tap: spin / zoom", (12, H - unit * 2), (160, 160, 160), max(2, W // 200))
    pygame.display.flip()

pygame.quit()
