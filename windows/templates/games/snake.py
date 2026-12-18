# YfeeCode pygame — игра «Змейка» на pgame — developer: @yfeeeee
"""Змейка. Свайп пальцем (или стрелки/WASD) меняет направление. Еда растит змейку и ускоряет её. Стена и хвост = конец.
Рекорд хранится в .save.json. Это шаблон: меняй настройки ниже и добавляй свои правила."""
import random

import pygame

from pgame import (BLACK, GREEN, RED, WHITE, YELLOW, Game, Label, Particles, Scene, data_get, draw_text, mix, pixel_art, record,
                   sfx, shade)

# ----- настройки -----
COLS = 15            # клеток по ширине
START_SPEED = 6.0    # клеток в секунду в начале
SPEED_UP = 0.3       # прибавка скорости за каждую еду
MAX_SPEED = 15.0
TOP = 120            # высота панели со счётом сверху
BOTTOM = 40          # отступ снизу
COLOR_A, COLOR_B = (34, 48, 44), (38, 54, 49)     # шахматное поле
SNAKE_COLOR = (90, 220, 120)

APPLE = pixel_art([
    "....g...", "...gg...", "..rrrrr.", ".rrRrrrr", ".rrRrrrr", ".rrrrrrr", ".rrrrrrr", "..rrrrr.",
], {"r": (230, 60, 60), "R": (255, 150, 150), "g": (80, 200, 80)}, 5)

DIRS = {"left": (-1, 0), "right": (1, 0), "up": (0, -1), "down": (0, 1)}


class Play(Scene):
    bg = (22, 26, 36)

    def on_enter(self):
        g = self.game
        self.cell = g.W // COLS
        self.ox = (g.W - COLS * self.cell) // 2
        self.rows = (g.H - TOP - BOTTOM) // self.cell
        self.oy = TOP
        self.parts = Particles()
        self.best = data_get("snake_best", 0)
        self.score_label = self.add(Label(lambda: "Счёт: %d" % self.score, (24, 40), 40, YELLOW, "midleft"))
        self.add(Label(lambda: "Рекорд: %d" % self.best, (g.W - 24, 40), 30, WHITE, "midright"))
        self.restart()

    def restart(self):
        cx, cy = COLS // 2, self.rows // 2
        self.body = [(cx - i, cy) for i in range(3)]    # голова — первый элемент
        self.dir = (1, 0)
        self.queue = []                                 # очередь поворотов (чтобы быстрые свайпы не терялись)
        self.speed, self.acc, self.score = START_SPEED, 0.0, 0
        self.dead = False
        self.apple = self.new_apple()

    def new_apple(self):
        free = [(x, y) for x in range(COLS) for y in range(self.rows) if (x, y) not in self.body]
        return random.choice(free) if free else None

    def turn(self, d):
        last = self.queue[-1] if self.queue else self.dir
        if d != last and (d[0] + last[0], d[1] + last[1]) != (0, 0) and len(self.queue) < 2:
            self.queue.append(d)

    def on_swipe(self, direction, t):
        self.turn(DIRS[direction])

    def on_key(self, key, down):
        keys = {pygame.K_LEFT: "left", pygame.K_a: "left", pygame.K_RIGHT: "right", pygame.K_d: "right",
                pygame.K_UP: "up", pygame.K_w: "up", pygame.K_DOWN: "down", pygame.K_s: "down"}
        if down and key in keys:
            self.turn(DIRS[keys[key]])

    def cell_center(self, c):
        return self.ox + c[0] * self.cell + self.cell // 2, self.oy + c[1] * self.cell + self.cell // 2

    def step(self):
        if self.queue:
            self.dir = self.queue.pop(0)
        head = (self.body[0][0] + self.dir[0], self.body[0][1] + self.dir[1])
        eating = head == self.apple
        tail = self.body if eating else self.body[:-1]
        if not (0 <= head[0] < COLS and 0 <= head[1] < self.rows) or head in tail:
            return self.die()
        self.body.insert(0, head)
        if eating:
            self.score += 1
            self.speed = min(MAX_SPEED, self.speed + SPEED_UP)
            self.parts.emit(*self.cell_center(head), 14, color=[RED, YELLOW], gravity=200)
            sfx("eat")
            self.apple = self.new_apple()
        else:
            self.body.pop()

    def die(self):
        self.dead = True
        sfx("lose")
        self.game.shake(14, 0.4)
        self.parts.emit(*self.cell_center(self.body[0]), 30, color=[SNAKE_COLOR, WHITE], gravity=300)
        new = record("snake_best", self.score)
        self.best = max(self.best, self.score)
        self.after(0.5, lambda: self.dialog(
            "Конец игры", ("Новый рекорд! " if new else "") + "Счёт: %d" % self.score,
            [("Заново", self.restart, GREEN), ("Выход", self.game.quit, RED)]))

    def update(self, dt):
        self.parts.update(dt)
        if self.dead:
            return
        self.acc += dt * self.speed
        while self.acc >= 1 and not self.dead:
            self.acc -= 1
            self.step()

    def draw(self, s):
        c = self.cell
        for y in range(self.rows):
            for x in range(COLS):
                s.fill(COLOR_A if (x + y) % 2 else COLOR_B, (self.ox + x * c, self.oy + y * c, c, c))
        pygame.draw.rect(s, (80, 95, 90), (self.ox - 3, self.oy - 3, COLS * c + 6, self.rows * c + 6), 3, border_radius=6)
        if self.apple:
            s.blit(pygame.transform.smoothscale(APPLE, (c - 6, c - 6)), (self.cell_center(self.apple)[0] - c // 2 + 3,
                                                                       self.cell_center(self.apple)[1] - c // 2 + 3))
        n = len(self.body)
        for i, cell in reversed(list(enumerate(self.body))):
            x, y = self.cell_center(cell)
            col = mix(shade(SNAKE_COLOR, 0.55), SNAKE_COLOR, 1 - i / max(1, n))
            pygame.draw.rect(s, col, (x - c // 2 + 2, y - c // 2 + 2, c - 4, c - 4), border_radius=c // 4)
        hx, hy = self.cell_center(self.body[0])
        px, py = -self.dir[1], self.dir[0]                       # вектор «вбок» от направления для глаз
        for k in (-1, 1):
            ex, ey = hx + self.dir[0] * c // 5 + px * k * c // 5, hy + self.dir[1] * c // 5 + py * k * c // 5
            pygame.draw.circle(s, WHITE, (ex, ey), c // 8 + 1)
            pygame.draw.circle(s, BLACK, (ex + self.dir[0] * 2, ey + self.dir[1] * 2), c // 16 + 1)
        self.parts.draw(s)
        if self.score == 0 and not self.dead:
            draw_text(s, "Свайпай, чтобы повернуть", (self.game.W // 2, self.game.H - 24), 26, (200, 205, 220), "midbottom", shadow=BLACK)


def make():
    g = Game("Змейка", size=(540, 960), mode="expand")
    g.push(Play())
    return g


if __name__ == "__main__":
    make().run()
