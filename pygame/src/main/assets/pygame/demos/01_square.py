# YfeeCode pygame prototype — developer: @yfeeeee
"""Demo 1: colored background, a moving square, tap = new color and jump to the tap point."""
import math
import random

import pygame

import pgkit

pygame.init()
screen = pgkit.open_screen()
W, H = screen.get_size()
clock = pygame.time.Clock()

size = max(60, W // 6)
x, y = W / 2, H / 2
vx, vy = W * 0.45, H * 0.30          # pixels per second
color = (0, 200, 120)
hue = 0.0
frames, n, running = pgkit.max_frames(), 0, True

while running:
    W, H = screen.get_size()  # the window can change size (PiP, split screen)
    dt = clock.tick(60) / 1000.0
    events = pygame.event.get()
    for e in events:
        if pgkit.wants_quit(e):
            running = False
    for kind, px, py in pgkit.pointer_events(events, W, H):
        if kind == "down":
            color = (random.randint(80, 255), random.randint(80, 255), random.randint(80, 255))
            x, y = px - size / 2, py - size / 2
    n += 1
    if frames and n >= frames:
        running = False
    hue += dt * 0.2
    bg = (int(30 + 25 * math.sin(hue)), int(30 + 25 * math.sin(hue + 2.1)), int(60 + 30 * math.sin(hue + 4.2)))
    x += vx * dt
    y += vy * dt
    if x < 0 or x > W - size:
        vx = -vx
        x = min(max(x, 0), W - size)
    if y < 0 or y > H - size:
        vy = -vy
        y = min(max(y, 0), H - size)
    screen.fill(bg)
    pygame.draw.rect(screen, color, (int(x), int(y), size, size), border_radius=size // 8)
    pgkit.draw_text(screen, "Tap me", (10, 10), (255, 255, 255), max(2, W // 160))
    pygame.display.flip()

pygame.quit()
