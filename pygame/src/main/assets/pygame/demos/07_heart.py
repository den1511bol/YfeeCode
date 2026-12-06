# YfeeCode — developer: @yfeeeee
"""Demo 7: heart made of words. A glowing title, then hundreds of "I love you" words fly out of the centre and form a
beating heart; a green code rain runs along the bottom. Tap: the words scatter and gather again.
Change TITLE / WORD / the colours below and watch the result (Live Preview)."""
import math
import random

import pygame

import pgkit

TITLE = "ssnory"          # text in the middle
WORD = "I love you"       # what the heart is made of
COUNT = 520               # number of words (less = faster on a weak phone)
PINK = (255, 60, 110)     # heart colour
BACK_TOP, BACK_BOTTOM = (8, 6, 22), (26, 14, 50)

pygame.init()
screen = pgkit.open_screen()
W, H = screen.get_size()
clock = pygame.time.Clock()
frames, n, running = pgkit.max_frames(), 0, True
rnd = random.Random(7)


def gradient(size, top, bottom):
    s = pygame.Surface(size)
    for y in range(size[1]):
        k = y / max(1, size[1] - 1)
        s.fill([int(top[i] + (bottom[i] - top[i]) * k) for i in range(3)], (0, y, size[0], 1))
    return s


def glow(radius, color):
    """Soft round light: bright in the middle, black at the edge (drawn with BLEND_ADD)."""
    s = pygame.Surface((radius * 2, radius * 2))
    for r in range(radius, 0, -3):
        k = (1 - r / radius) ** 2
        pygame.draw.circle(s, [int(c * k * 0.75) for c in color], (radius, radius), r)
    return s


def text_surface(text, size, color, bold=False):
    if pgkit.font_ok():
        return pgkit.get_font(size, bold=bold).render(text, True, color)
    surf = pygame.Surface((max(4, len(text) * size * 3 // 5), size), pygame.SRCALPHA)
    pgkit.draw_text(surf, text, (0, 0), color, scale=max(1, size // 8))
    return surf


# ---- the picture --------------------------------------------------------------------------------------------------
UNIT = min(W, H * 0.62) * 0.36           # heart half-size in pixels
CX, CY = W / 2, H * 0.44
background = gradient((W, H), BACK_TOP, BACK_BOTTOM)
halo = glow(int(UNIT * 1.9), (255, 30, 90))
title_font_size = max(14, int(W / 9))
title_surf = text_surface(TITLE, title_font_size, (255, 235, 240), bold=True)
title_glow = text_surface(TITLE, title_font_size, (255, 90, 140), bold=True)


def heart_point():
    """Random point inside the heart: (x^2+y^2-1)^3 - x^2*y^3 <= 0."""
    while True:
        x, y = rnd.uniform(-1.25, 1.25), rnd.uniform(-1.2, 1.3)
        if (x * x + y * y - 1) ** 3 - x * x * y ** 3 <= 0:
            return x, -y


# a few ready-made word pictures (size x angle x colour): rotating a text every frame would be too slow
SPRITES = []
base = max(8, int(W / 46))
for size in (base, int(base * 1.3), int(base * 1.7), int(base * 2.2)):
    for color in (PINK, (255, 120, 150), (255, 220, 230), (220, 20, 70)):
        src = text_surface(WORD, size, color)
        for angle in range(0, 360, 30):
            SPRITES.append(pygame.transform.rotate(src, angle).convert_alpha())


class Word:
    def __init__(self):
        self.tx, self.ty = heart_point()            # place in the heart (-1..1)
        self.sprite = rnd.choice(SPRITES)
        self.reset(rnd.uniform(0.6, 3.2))

    def reset(self, delay):
        self.x, self.y = CX, CY
        self.vx = self.vy = 0.0
        self.delay = delay
        self.ang = rnd.uniform(0, math.tau)         # swirl direction while flying out

    def update(self, dt, scale):
        if self.delay > 0:
            self.delay -= dt
            return
        gx, gy = CX + self.tx * UNIT * scale, CY + self.ty * UNIT * scale
        self.vx += ((gx - self.x) * 14 - self.vx * 5.5) * dt     # spring to the place
        self.vy += ((gy - self.y) * 14 - self.vy * 5.5) * dt
        self.x += self.vx * dt
        self.y += self.vy * dt

    def scatter(self, px, py):
        d = math.hypot(self.x - px, self.y - py) + 1
        push = 900 / (1 + d / 80)
        self.vx += (self.x - px) / d * push
        self.vy += (self.y - py) / d * push


words = [Word() for _ in range(COUNT)]

# ---- the code rain --------------------------------------------------------------------------------------------------
RAIN_H = int(H * 0.16)
cols = max(6, W // max(10, int(W / 26)))
col_w = W / cols
rain_font = max(10, int(W / 40))
glyphs = [text_surface(ch, rain_font, (60, 255, 120)) for ch in "01アイウエオカキクabcdef{}<>/=+*"]
drops = [[rnd.uniform(0, RAIN_H), rnd.uniform(40, 160), rnd.randrange(len(glyphs))] for _ in range(cols)]

t = 0.0
shown = COUNT            # drops by itself if the phone is too slow
fps_check = 0.0
while running:
    dt = min(clock.tick(60) / 1000.0, 0.05)
    t += dt
    events = pygame.event.get()
    for e in events:
        if pgkit.wants_quit(e):
            running = False
    for kind, px, py in pgkit.pointer_events(events, W, H):
        if kind == "down":
            for w in words:
                w.scatter(px, py)
    n += 1
    if frames and n >= frames:
        running = False

    fps_check += dt
    if fps_check >= 1.0:
        fps_check = 0.0
        if clock.get_fps() < 35 and shown > 120:
            shown -= 60

    # heartbeat: two quick beats and a pause
    phase = (t * 1.25) % 1.0
    beat = max(0.0, math.sin(phase * math.pi * 4)) * (1 - phase) if phase < 0.5 else 0.0
    scale = 1.0 + 0.07 * beat
    show = min(1.0, max(0.0, (t - 0.3) / 1.2))                      # title appears

    screen.blit(background, (0, 0))
    gs = int(halo.get_width() * (0.85 + 0.25 * min(1.0, t / 3.0) + 0.1 * beat))
    g = pygame.transform.smoothscale(halo, (gs, gs))
    screen.blit(g, (CX - gs / 2, CY - gs / 2), special_flags=pygame.BLEND_ADD)

    for w in words[:shown]:
        w.update(dt, scale)
        if w.delay <= 0:
            screen.blit(w.sprite, (w.x - w.sprite.get_width() / 2, w.y - w.sprite.get_height() / 2))

    # title: glow underneath, white text on top
    tw, th = title_surf.get_size()
    title_glow.set_alpha(int(255 * show))
    title_surf.set_alpha(int(255 * show))
    for dx, dy in ((-2, 0), (2, 0), (0, -2), (0, 2)):
        screen.blit(title_glow, (CX - tw / 2 + dx, CY - th / 2 + dy))
    screen.blit(title_surf, (CX - tw / 2, CY - th / 2))

    # code rain along the bottom, fading upwards
    for i, d in enumerate(drops):
        d[0] = (d[0] + d[1] * dt) % (RAIN_H + 40)
        for k in range(5):
            gy = H - RAIN_H + d[0] - k * rain_font * 1.2 - 40
            if H - RAIN_H <= gy < H:
                gl = glyphs[(d[2] + k * 3) % len(glyphs)]
                gl.set_alpha(max(0, 255 - k * 55))
                screen.blit(gl, (i * col_w, gy))
    pygame.display.flip()

pygame.quit()
