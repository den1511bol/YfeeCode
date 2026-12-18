# YfeeCode pygame prototype — developer: @yfeeeee
"""Demo 3: a small game. Tap the circles before they shrink away. Missed circle = -1 life; 3 lives. Tap to restart."""
import math
import random

import pygame

import pgkit

pygame.init()
screen = pgkit.open_screen()
W, H = screen.get_size()
clock = pygame.time.Clock()
S = max(2, W // 160)                # text scale
R0 = max(40, W // 7)                # start radius of a circle
frames, n, running = pgkit.max_frames(), 0, True


def new_game():
    return {"circles": [], "score": 0, "lives": 3, "timer": 0.0, "over": False}


def spawn(g):
    # the game gets faster with the score
    life = max(0.9, 2.4 - g["score"] * 0.04)
    g["circles"].append({
        "x": random.randint(R0, W - R0), "y": random.randint(R0 + 60, H - R0),
        "r": R0, "t": life, "life": life,
        "c": random.choice([(255, 110, 90), (110, 220, 140), (110, 170, 255), (255, 210, 90)]),
    })


game = new_game()
while running:
    W, H = screen.get_size()  # the window can change size (PiP, split screen)
    dt = clock.tick(60) / 1000.0
    events = pygame.event.get()
    for e in events:
        if pgkit.wants_quit(e):
            running = False
    taps = [(px, py) for kind, px, py in pgkit.pointer_events(events, W, H) if kind == "down"]
    n += 1
    if frames and n >= frames:
        running = False

    if game["over"]:
        if taps:
            game = new_game()
    else:
        for px, py in taps:
            for c in reversed(game["circles"]):
                if math.hypot(px - c["x"], py - c["y"]) <= c["r"] * 1.15:   # a bit of slack for fingers
                    game["circles"].remove(c)
                    game["score"] += 1
                    break
        game["timer"] -= dt
        if game["timer"] <= 0:
            spawn(game)
            game["timer"] = max(0.45, 1.1 - game["score"] * 0.02)
        for c in game["circles"][:]:
            c["t"] -= dt
            c["r"] = max(2, R0 * c["t"] / c["life"])
            if c["t"] <= 0:
                game["circles"].remove(c)
                game["lives"] -= 1
        if game["lives"] <= 0:
            game["over"] = True

    screen.fill((16, 24, 40))
    for c in game["circles"]:
        pygame.draw.circle(screen, c["c"], (int(c["x"]), int(c["y"])), int(c["r"]))
        pygame.draw.circle(screen, (255, 255, 255), (int(c["x"]), int(c["y"])), int(c["r"]), 3)
    pgkit.draw_text(screen, "SCORE %d" % game["score"], (10, 10), (255, 255, 255), S)
    for i in range(game["lives"]):
        pygame.draw.circle(screen, (255, 80, 80), (W - 30 - i * 36, 24), 12)
    if game["over"]:
        msg = "GAME OVER"
        tw, th = pgkit.text_size(msg, S * 2)
        pgkit.draw_text(screen, msg, ((W - tw) // 2, H // 2 - th), (255, 255, 255), S * 2)
        msg2 = "TAP TO RESTART"
        tw, th = pgkit.text_size(msg2, S)
        pgkit.draw_text(screen, msg2, ((W - tw) // 2, H // 2 + th), (200, 200, 220), S)
    pygame.display.flip()

pygame.quit()
