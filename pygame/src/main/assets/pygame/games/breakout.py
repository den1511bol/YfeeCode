# YfeeCode pygame — арканоид (Breakout) на pgame — developer: @yfeeeee
"""Арканоид: веди платформу пальцем по горизонтали, тапни, чтобы запустить шарик. Разбей все кирпичи — уровень растёт, шарик быстрее.
Стрелки/A/D на десктопе. Рекорд хранится в .save.json."""
import math
import random

import pygame

from pgame import (GREEN, RED, WHITE, YELLOW, Game, Label, Particles, Scene, circle_rect_overlap, clamp, data_get, draw_text, record, sfx, shade)

# ----- настройки -----
COLS = 9               # кирпичей в ряду
ROWS = 5               # рядов на первом уровне (+1 за каждый следующий, максимум 9)
BRICK_H = 34
GAP = 4
PADDLE_W, PADDLE_H = 130, 22
BALL_R = 11
BALL_SPEED = 470.0     # скорость на первом уровне
SPEED_PER_LEVEL = 40.0
LIVES = 3
PADDLE_KEYS = 650.0    # скорость платформы с клавиатуры
COLORS = [(235, 80, 80), (245, 150, 60), (240, 215, 70), (100, 205, 100), (80, 170, 235), (150, 110, 230), (235, 110, 190)]


class Play(Scene):
    bg = (16, 18, 34)

    def on_enter(self):
        g = self.game
        self.parts = Particles()
        self.best = data_get("breakout_best", 0)
        self.add(Label(lambda: "Счёт: %d" % self.score, (20, 34), 32, YELLOW, "midleft"))
        self.add(Label(lambda: "Уровень %d" % self.level, (g.W // 2, 34), 28, WHITE, "center"))
        self.add(Label(lambda: "Жизни: %d" % self.lives, (g.W - 20, 34), 28, WHITE, "midright"))
        self.restart()

    def restart(self):
        self.score, self.lives, self.level, self.dead = 0, LIVES, 1, False
        self.build()

    def build(self):
        g = self.game
        bw = (g.W - 30 - (COLS - 1) * GAP) / COLS
        self.bricks = []     # [Rect, цвет, прочность]
        for r in range(min(9, ROWS + self.level - 1)):
            for c in range(COLS):
                rect = pygame.Rect(15 + c * (bw + GAP), 90 + r * (BRICK_H + GAP), int(bw), BRICK_H)
                self.bricks.append([rect, COLORS[r % len(COLORS)], 2 if r < (self.level - 1) // 2 else 1])
        self.paddle = pygame.Rect(0, 0, PADDLE_W, PADDLE_H)
        self.paddle.midtop = (g.W // 2, g.H - 130)
        self.stick()

    def stick(self):
        """Шарик лежит на платформе до тапа."""
        self.ball = [self.paddle.centerx, self.paddle.top - BALL_R - 1]
        self.vel = None

    def launch(self):
        if self.vel is None and not self.dead:
            sp = BALL_SPEED + SPEED_PER_LEVEL * (self.level - 1)
            a = math.radians(random.uniform(-25, 25) - 90)
            self.vel = [math.cos(a) * sp, math.sin(a) * sp]
            sfx("shoot", 0.3)

    def on_touch(self, kind, t):
        if kind in ("down", "move") and not self.dead:
            self.paddle.centerx = int(clamp(t.x, PADDLE_W // 2, self.game.W - PADDLE_W // 2))

    def on_tap(self, x, y):
        self.launch()

    def on_key(self, key, down):
        if down and key == pygame.K_SPACE:
            self.launch()

    def lose_ball(self):
        self.lives -= 1
        sfx("hit")
        self.game.shake(10, 0.3)
        if self.lives <= 0:
            self.dead = True
            new = record("breakout_best", self.score)
            self.best = max(self.best, self.score)
            self.after(0.5, lambda: self.dialog("Игра окончена", ("Новый рекорд! " if new else "") + "Счёт: %d" % self.score,
                                                [("Заново", self.restart, GREEN), ("Выход", self.game.quit, RED)]))
        else:
            self.stick()

    def update(self, dt):
        g = self.game
        self.parts.update(dt)
        if self.dead:
            return
        ax, _ = g.axis()
        if ax:
            self.paddle.x = int(clamp(self.paddle.x + ax * PADDLE_KEYS * dt, 0, g.W - PADDLE_W))
        self.paddle.y = g.H - 130
        if self.vel is None:
            self.ball = [self.paddle.centerx, self.paddle.top - BALL_R - 1]
            return
        steps = max(1, int(math.hypot(*self.vel) * dt / (BALL_R * 0.8)))   # маленькие шаги: шарик не пролетает сквозь кирпич
        for _ in range(steps):
            self.ball[0] += self.vel[0] * dt / steps
            self.ball[1] += self.vel[1] * dt / steps
            self.collide()
            if self.vel is None:
                return

    def collide(self):
        bx, by = self.ball
        if bx < BALL_R:
            self.ball[0], self.vel[0] = BALL_R, abs(self.vel[0])
        elif bx > self.game.W - BALL_R:
            self.ball[0], self.vel[0] = self.game.W - BALL_R, -abs(self.vel[0])
        if by < 60 + BALL_R:
            self.ball[1], self.vel[1] = 60 + BALL_R, abs(self.vel[1])
        if by > self.game.H + BALL_R:
            return self.lose_ball()
        p = self.paddle
        if self.vel[1] > 0 and circle_rect_overlap(bx, by, BALL_R, p):
            off = clamp((bx - p.centerx) / (p.w / 2), -1, 1)       # куда ударили: угол отскока
            sp = math.hypot(*self.vel)
            a = math.radians(-90 + off * 62)
            self.vel = [math.cos(a) * sp, math.sin(a) * sp]
            self.ball[1] = p.top - BALL_R
            sfx("bounce", 0.4)
        for br in self.bricks:
            r = br[0]
            if circle_rect_overlap(bx, by, BALL_R, r):
                dx = min(abs(bx - r.left), abs(bx - r.right))
                dy = min(abs(by - r.top), abs(by - r.bottom))
                if dx < dy:
                    self.vel[0] = -self.vel[0]
                else:
                    self.vel[1] = -self.vel[1]
                br[2] -= 1
                if br[2] <= 0:
                    self.bricks.remove(br)
                    self.score += 10
                    self.parts.emit(r.centerx, r.centery, 10, color=[br[1], WHITE], gravity=500, speed=(40, 200))
                    sfx("coin", 0.4)
                else:
                    sfx("click", 0.5)
                if not self.bricks:
                    self.level += 1
                    sfx("win")
                    self.build()
                break

    def draw(self, s):
        g = self.game
        pygame.draw.line(s, (60, 66, 100), (0, 60), (g.W, 60), 2)
        for r, col, hp in self.bricks:
            pygame.draw.rect(s, shade(col, 0.6) if hp > 1 else col, r, border_radius=6)
            pygame.draw.rect(s, shade(col, 1.35), (r.x + 3, r.y + 3, r.w - 6, 6), border_radius=3)
            if hp > 1:
                pygame.draw.rect(s, WHITE, r, 2, border_radius=6)
        pygame.draw.rect(s, (200, 210, 235), self.paddle, border_radius=10)
        pygame.draw.rect(s, (110, 130, 200), (self.paddle.x, self.paddle.bottom - 7, self.paddle.w, 7), border_radius=4)
        pygame.draw.circle(s, WHITE, (int(self.ball[0]), int(self.ball[1])), BALL_R)
        pygame.draw.circle(s, YELLOW, (int(self.ball[0]), int(self.ball[1])), BALL_R - 4)
        self.parts.draw(s)
        if self.vel is None and not self.dead:
            draw_text(s, "Тапни, чтобы запустить", (g.W // 2, g.H // 2 + 60), 30, WHITE, "center", shadow=(0, 0, 0))


def make():
    g = Game("Арканоид", size=(540, 960), mode="expand")
    g.push(Play())
    return g


if __name__ == "__main__":
    make().run()
