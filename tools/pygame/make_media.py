#!/usr/bin/env python3
# YfeeCode pygame — developer: @yfeeeee
"""Regenerates pygame/src/main/assets/pygame/media/gem.png (a 128x128 gem with transparency, used by demo 05_image).
Needs pygame-ce with pygame.image:  python3 tools/pygame/make_media.py"""
import math
import os

os.environ.setdefault("SDL_VIDEODRIVER", "dummy")
import pygame

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "pygame", "src", "main", "assets", "pygame", "media", "gem.png")


def main():
    pygame.display.init()
    s = pygame.Surface((128, 128), pygame.SRCALPHA)
    cx, cy = 64, 66
    pts = [(cx, 8), (118, 44), (cx, 122), (10, 44)]
    pygame.draw.polygon(s, (40, 200, 170, 255), pts)
    pygame.draw.polygon(s, (120, 240, 215, 255), [pts[0], pts[1], (cx, 52), (cx - 54, 44)])
    pygame.draw.polygon(s, (20, 130, 125, 255), [(cx, 52), pts[1], pts[2]])
    pygame.draw.polygon(s, (30, 165, 150, 255), [(cx, 52), pts[2], pts[3]])
    pygame.draw.polygon(s, (10, 70, 80, 255), pts, 3)
    for a in (0.2, 0.45):  # soft highlight
        pygame.draw.circle(s, (215, 255, 245, 255), (int(cx - 22 + 30 * a), int(30 + 20 * math.sin(a))), 5)
    out = os.path.normpath(OUT)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    pygame.image.save(s, out)
    print("saved", out, os.path.getsize(out), "bytes")


if __name__ == "__main__":
    main()
