# YfeeCode — developer: @yfeeeee
"""Demo 8: New Year tree made of glowing symbols. A 3D tree (points + ornaments + gifts) slowly turns, the year appears
letter by letter, fireworks go off behind it. Pure Python (no numpy). Change YEAR / SYMBOLS / COUNT and watch it (Live Preview).
Tap: a firework where you touch."""
import math
import random

import pygame

import pgkit

YEAR = "2027"
SYMBOLS = "01*+#@%&"        # characters the picture is built from
COUNT = 1500                # points of the tree (less = faster on a weak phone)
SPEED = 0.55                # turning speed, radians per second

pygame.init()
screen = pgkit.open_screen()
W, H = screen.get_size()
clock = pygame.time.Clock()
frames, n, running = pgkit.max_frames(), 0, True
rnd = random.Random(2027)

CX, CY = W / 2, H * 0.56
UNIT = min(W, H * 0.6) * 0.30            # tree radius scale in pixels
FOCAL = 3.2                              # perspective strength
BASE = max(9, int(W / 50))               # glyph size in pixels

# ---- glyph pictures: (symbol, colour, size) -> Surface, made on demand and kept ------------------------------------------
_glyphs = {}


def glyph(ch, color, size):
    key = (ch, color, size)
    g = _glyphs.get(key)
    if g is None:
        if pgkit.font_ok():
            g = pgkit.get_font(size, bold=True).render(ch, True, color).convert_alpha()
        else:
            g = pygame.Surface((max(2, size // 2), max(2, size // 2)), pygame.SRCALPHA)
            g.fill(color)
        _glyphs[key] = g
    return g


def hsv(h, s=1.0, v=1.0):
    c = pygame.Color(0)
    c.hsva = (h % 360, int(s * 100), int(v * 100), 100)
    return (c.r, c.g, c.b)


def quant(color, step=32):
    """Few different colours -> few glyph pictures to keep in memory."""
    return tuple(min(255, (c // step) * step + step // 2) for c in color)


# ---- the 3D scene: list of points [x, y, z, colour, size, symbol, appear_time] ----------------------------------------
points = []


def add(x, y, z, color, size, appear, ch=None):
    points.append([x, y, z, quant(color), size, ch or rnd.choice(SYMBOLS), appear])


# 1) the tree: a cone made of rings; the colour goes through the rainbow from the top to the bottom
for i in range(COUNT):
    t = rnd.random() ** 0.8                       # 0 = top, 1 = bottom
    y = -1.25 + t * 2.15
    r = (0.08 + t * 0.95) * (0.65 + 0.35 * rnd.random())
    a = rnd.uniform(0, math.tau)
    add(math.cos(a) * r, y, math.sin(a) * r, hsv(120 + t * 200 + rnd.uniform(-20, 20), 0.85, 0.95), 1.0, 0.4 + t * 2.2)
# 2) garland: a spiral of warm lights
for i in range(220):
    t = i / 220
    a = t * math.tau * 5
    r = (0.1 + t * 0.95) * 1.02
    add(math.cos(a) * r, -1.2 + t * 2.1, math.sin(a) * r, (255, 210, 90), 1.15, 3.4 + t * 1.5, "*")
# 3) ornaments: bigger round balls
for i in range(60):
    t = rnd.uniform(0.15, 0.95)
    a = rnd.uniform(0, math.tau)
    r = (0.08 + t * 0.95) * 1.04
    add(math.cos(a) * r, -1.25 + t * 2.15, math.sin(a) * r,
        rnd.choice([(230, 40, 50), (240, 190, 40), (60, 120, 240), (240, 240, 250)]), 1.9, 4.2 + rnd.random() * 2.0, "@")
# 4) the star on top
for i in range(40):
    a = rnd.uniform(0, math.tau)
    r = rnd.uniform(0, 0.12)
    add(math.cos(a) * r, -1.38 + rnd.uniform(-0.1, 0.1), math.sin(a) * r, (255, 215, 60), 1.7, 2.8, "*")
# 5) snowy round stand
for i in range(800):
    a = rnd.uniform(0, math.tau)
    r = math.sqrt(rnd.random()) * 1.35
    add(math.cos(a) * r, 0.98 + rnd.uniform(-0.02, 0.02), math.sin(a) * r, (225, 228, 238), 0.7, 1.2 + r * 0.8, "#")
# 6) gifts: little boxes (points on the surface) around the stand
for gx, gz, s, col in ((0.95, 0.5, 0.2, (210, 40, 50)), (-0.9, 0.7, 0.22, (50, 170, 80)), (0.4, -1.0, 0.18, (60, 110, 230)),
                       (-0.55, -0.9, 0.16, (240, 190, 50)), (1.1, -0.3, 0.14, (180, 60, 200))):
    for k in range(34):
        u, v, w = rnd.uniform(-s, s), rnd.uniform(-s, s), rnd.choice((-s, s))
        face = rnd.randrange(3)
        px, py, pz = (w, u, v) if face == 0 else ((u, w, v) if face == 1 else (u, v, w))
        add(gx + px, 0.95 - s + py, gz + pz, col if k % 5 else (255, 255, 255), 1.3, 5.0 + rnd.random(), "#")

# ---- the year: points from a rendered text, flat in front of the tree ------------------------------------------------------
year_points = []
if pgkit.font_ok():
    fnt = pgkit.get_font(max(20, int(W / 3.3)), bold=True)
    mask = fnt.render(YEAR, True, (255, 255, 255))
    mw, mh = mask.get_size()
    step = max(3, int(W / 130))
    lw = mw / len(YEAR)
    for yy in range(0, mh, step):
        for xx in range(0, mw, step):
            if mask.get_at((xx, yy))[3] > 128:
                letter = min(len(YEAR) - 1, int(xx / lw))
                year_points.append((CX - mw / 2 + xx, CY - UNIT * 2.55 + yy - mh / 2, letter, rnd.choice("01#@")))
YEAR_COLOR = (255, 170, 40)

# ---- stars and fireworks ----------------------------------------------------------------------------------------------------
stars = [(rnd.uniform(0, W), rnd.uniform(0, H), rnd.uniform(0, math.tau), rnd.uniform(0.6, 1.8)) for _ in range(90)]
sparks = []           # [x, y, vx, vy, life, colour, symbol]


def firework(x, y, count=70):
    base_h = rnd.uniform(0, 360)
    for _ in range(count):
        a = rnd.uniform(0, math.tau)
        v = rnd.uniform(40, 220) * W / 540
        sparks.append([x, y, math.cos(a) * v, math.sin(a) * v, rnd.uniform(0.8, 1.7),
                       quant(hsv(base_h + rnd.uniform(-25, 25), 0.8, 1.0)), rnd.choice("*+.")])
    del sparks[:-420]


t = 0.0
shown_scale = 1.0
next_fw = 5.5
fps_timer = 0.0
while running:
    dt = min(clock.tick(60) / 1000.0, 0.05)
    t += dt
    events = pygame.event.get()
    for e in events:
        if pgkit.wants_quit(e):
            running = False
    for kind, px, py in pgkit.pointer_events(events, W, H):
        if kind == "down":
            firework(px, py, 90)
    n += 1
    if frames and n >= frames:
        running = False
    W, H = screen.get_size()

    fps_timer += dt
    if fps_timer >= 1.0:
        fps_timer = 0.0
        if clock.get_fps() < 32 and shown_scale > 0.35:
            shown_scale -= 0.15
    if t > next_fw:
        next_fw = t + rnd.uniform(0.8, 2.0)
        firework(rnd.uniform(W * 0.1, W * 0.9), rnd.uniform(H * 0.12, H * 0.42))

    screen.fill((3, 3, 10))
    for sx, sy, ph, sp in stars:
        v = int(70 + 70 * math.sin(t * sp + ph))
        screen.fill((v, v, v + 20), (sx, sy, 2, 2))

    # fireworks (behind the tree)
    for s in sparks:
        s[3] += 160 * dt
        s[0] += s[2] * dt
        s[1] += s[3] * dt
        s[4] -= dt
    sparks[:] = [s for s in sparks if s[4] > 0]
    for x, y, _, _, life, col, ch in sparks:
        g = glyph(ch, col, max(6, int(BASE * (0.6 + life * 0.5))))
        g.set_alpha(int(255 * min(1.0, life)))
        screen.blit(g, (x, y))

    # the tree: turn, project, far points first
    ang = t * SPEED
    ca, sa = math.cos(ang), math.sin(ang)
    bob = math.sin(t * 1.3) * 0.02
    draw = []
    limit = int(len(points) * shown_scale)
    for k in range(limit):
        x, y, z, col, size, ch, appear = points[k]
        if t < appear:
            continue
        grow = min(1.0, (t - appear) / 0.9)
        rx = x * ca - z * sa
        rz = x * sa + z * ca
        k_persp = FOCAL / (FOCAL + rz)
        px = CX + rx * UNIT * k_persp * grow
        py = CY + (y * grow + bob) * UNIT * k_persp
        draw.append((rz, px, py, col, size * k_persp, ch))
    draw.sort(key=lambda d: -d[0])
    for rz, px, py, col, size, ch in draw:
        g = glyph(ch, col, max(5, int(BASE * size)))
        screen.blit(g, (px - g.get_width() / 2, py - g.get_height() / 2))

    # the year: letter after letter
    for x, y, letter, ch in year_points:
        k = t - (0.7 + letter * 0.9)
        if k <= 0:
            continue
        a = min(1.0, k / 0.8)
        g = glyph(ch, YEAR_COLOR, max(5, int(BASE * 1.05)))
        screen.blit(g, (x, y - (1 - a) * H * 0.08))
    pygame.display.flip()

pygame.quit()
