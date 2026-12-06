# YfeeCode, урок 16 — developer: @yfeeeee
import random

import pygame
from pgame import GREEN, RED, Game, Label, Scene, WHITE, record

COLS = 12
DIRS = {"left": (-1, 0), "right": (1, 0), "up": (0, -1), "down": (0, 1)}


class Play(Scene):
    bg = (22, 26, 36)

    def on_enter(self):
        self.cell = self.W // COLS
        self.rows = (self.H - 160) // self.cell
        self.body = [(5, 5), (4, 5), (3, 5)]
        self.dir = (1, 0)
        self.apple = (8, 5)
        self.score = 0
        self.dead = False
        self.add(Label(lambda: "Счёт: %d" % self.score, (24, 40), 36, WHITE, "midleft"))
        self.every(0.2, self.step)

    def on_swipe(self, direction, t):
        d = DIRS[direction]
        if (d[0] + self.dir[0], d[1] + self.dir[1]) != (0, 0):
            self.dir = d

    def step(self):
        if self.dead:
            return
        hx, hy = self.body[0]
        head = (hx + self.dir[0], hy + self.dir[1])
        if not (0 <= head[0] < COLS and 0 <= head[1] < self.rows) or head in self.body:
            self.dead = True
            record("lesson_snake", self.score)
            return
        self.body.insert(0, head)
        if head == self.apple:
            self.score += 1
            self.apple = (random.randrange(COLS), random.randrange(self.rows))
        else:
            self.body.pop()

    def cell_rect(self, c):
        return (c[0] * self.cell, 120 + c[1] * self.cell, self.cell - 2, self.cell - 2)

    def draw(self, surf):
        pygame.draw.rect(surf, RED, self.cell_rect(self.apple))
        for c in self.body:
            pygame.draw.rect(surf, GREEN, self.cell_rect(c))


Game("Змейка", size=(540, 960), mode="expand").run(Play())
