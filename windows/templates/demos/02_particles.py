# YfeeCode pygame prototype — developer: @yfeeeee
"""Demo 2: particles. Touch and drag: sparks fly from the finger and fall down (at most 300 at a time)."""
import math
import random

import pygame

import pgkit

pygame.init()
screen = pgkit.open_screen()
W, H = screen.get_size()
clock = pygame.time.Clock()

MAX_PARTICLES = 300
particles = []          # [x, y, vx, vy, life, color]
touch = None            # current finger position or None
frames, n, running = pgkit.max_frames(), 0, True


def burst(px, py, count):
    for _ in range(count):
        a = random.uniform(0, math.tau)
        v = random.uniform(80, 420)
        c = random.choice([(255, 90, 60), (255, 200, 60), (255, 255, 160), (255, 140, 200)])
        particles.append([px, py, math.cos(a) * v, math.sin(a) * v - 120, random.uniform(0.6, 1.6), c])
    del particles[:-MAX_PARTICLES]


while running:
    W, H = screen.get_size()  # the window can change size (PiP, split screen)
    dt = clock.tick(60) / 1000.0
    events = pygame.event.get()
    for e in events:
        if pgkit.wants_quit(e):
            running = False
    for kind, px, py in pgkit.pointer_events(events, W, H):
        if kind == "down":
            touch = (px, py)
            burst(px, py, 40)
        elif kind == "move":
            touch = (px, py)
        elif kind == "up":
            touch = None
    if touch:
        burst(touch[0], touch[1], 4)
    n += 1
    if frames and n >= frames:
        running = False

    for p in particles:
        p[3] += 600 * dt             # gravity
        p[0] += p[2] * dt
        p[1] += p[3] * dt
        p[4] -= dt
    particles[:] = [p for p in particles if p[4] > 0 and p[1] < H + 20]

    screen.fill((10, 8, 24))
    for x, y, _, _, life, c in particles:
        k = min(1.0, life)
        r = max(2, int(W / 90 * k))
        pygame.draw.circle(screen, (int(c[0] * k), int(c[1] * k), int(c[2] * k)), (int(x), int(y)), r)
    pgkit.draw_text(screen, "Touch and drag", (10, 10), (200, 200, 255), max(2, W // 160))
    pygame.display.flip()

pygame.quit()
