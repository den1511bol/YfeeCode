# YfeeCode pygame — игра «Птичка» (Flappy) на pgame — developer: @yfeeeee
"""Птичка: тап — взмах крыльями. Пролетай между трубами, не касайся труб, земли и неба. Рекорд хранится в .save.json."""
import math
import random

import pygame

from pgame import (GREEN, RED, WHITE, YELLOW, Animation, Game, Label, Particles, Scene, Sprite, circle_rect_overlap, data_get, mix,
                   pixel_art, record, sfx)

# ----- настройки -----
GRAVITY = 1700.0     # пикс/с²
FLAP = -560.0        # скорость взмаха вверх
SPEED = 210.0        # скорость движения труб
GAP = 230            # просвет между трубами
PIPE_W = 96
PIPE_EVERY = 1.55    # секунд между трубами
GROUND_H = 110
SKY_TOP, SKY_BOTTOM = (70, 150, 220), (170, 220, 245)

PAL = {"y": (255, 210, 60), "o": (240, 150, 40), "w": (255, 255, 255), "k": (30, 30, 40), "r": (230, 70, 60)}
BIRD1 = ["...yyyyy....", "..yyyyyyyw..", ".yyyyyywwk..", ".yoyyyyywwrr", ".oooyyyyyrr.", "..ooyyyyy...", "...yyyy....."]
BIRD2 = ["...yyyyy....", "..yyyyyyyw..", ".yyoyyywwk..", ".yooyyyywwrr", ".yyyyyyyyrr.", "..yyyyyyy...", "...yyyy....."]


class Play(Scene):
    bg = None

    def on_enter(self):
        g = self.game
        self.sky = pygame.Surface((1, g.H))
        for y in range(g.H):
            self.sky.set_at((0, y), mix(SKY_TOP, SKY_BOTTOM, y / g.H))
        self.sky = pygame.transform.scale(self.sky, (g.W, g.H))
        self.bird = Sprite(x=g.W * 0.3, y=g.H * 0.45, size=(48, 36))
        self.bird.add_anim("fly", Animation([pixel_art(BIRD1, PAL, 4), pixel_art(BIRD2, PAL, 4)], fps=8))
        self.bird.radius = 19
        self.clouds = [[random.uniform(0, g.W), random.uniform(40, g.H * 0.5), random.uniform(15, 40), random.uniform(0.6, 1.4)]
                       for _ in range(6)]
        self.parts = Particles()
        self.best = data_get("flappy_best", 0)
        self.add(Label(lambda: str(self.score), (g.W // 2, 110), 96, WHITE, "center"))
        self.hint = self.add(Label("Тапни, чтобы взлететь", (g.W // 2, g.H * 0.62), 32, WHITE, "center",
                                   layout=lambda gg: (gg.W // 2, gg.H * 0.62)))
        self.reset()

    def reset(self):
        g = self.game
        self.pipes = []              # [x, центр просвета, засчитана ли]
        self.state = "ready"
        self.score, self.t, self.ground = 0, 0.0, 0.0
        self.bird.x, self.bird.y, self.bird.vy, self.bird.angle = g.W * 0.3, g.H * 0.45, 0.0, 0
        self.hint.visible = True

    def flap(self):
        if self.state == "dead":
            return
        if self.state == "ready":
            self.state = "play"
            self.hint.visible = False
        self.bird.vy = FLAP
        sfx("jump", 0.5)
        self.parts.emit(self.bird.x - 16, self.bird.y, 5, speed=(30, 90), angle=(150, 210), color=WHITE, life=(0.2, 0.4))

    def on_touch(self, kind, t):
        if kind == "down":
            self.flap()

    def on_key(self, key, down):
        if down and key in (pygame.K_SPACE, pygame.K_UP):
            self.flap()

    def die(self):
        self.state = "dead"
        sfx("hit")
        self.game.shake(12, 0.35)
        self.parts.emit(self.bird.x, self.bird.y, 24, color=[YELLOW, WHITE, RED], gravity=500)
        new = record("flappy_best", self.score)
        self.best = max(self.best, self.score)
        self.after(0.7, lambda: self.dialog("Конец игры", ("Новый рекорд! " if new else "") + "Счёт: %d  Рекорд: %d" % (self.score, self.best),
                                            [("Ещё раз", self.reset, GREEN), ("Выход", self.game.quit, RED)]))

    def update(self, dt):
        g, b = self.game, self.bird
        self.parts.update(dt)
        for c in self.clouds:
            c[0] = (c[0] - c[2] * dt) % (g.W + 160)
        if self.state == "ready":
            self.t += dt
            b.y = g.H * 0.45 + 12 * math.sin(self.t * 5)
            b.anim.update(dt)
            b.image = b.anim.image
            return
        if self.state == "play":
            self.ground = (self.ground + SPEED * dt) % 48
            self.t += dt
            if not self.pipes or self.pipes[-1][0] < g.W - SPEED * PIPE_EVERY:
                lo, hi = 150 + GAP // 2, g.H - GROUND_H - 120 - GAP // 2
                self.pipes.append([g.W + PIPE_W, random.randint(lo, hi), False])
            for p in self.pipes:
                p[0] -= SPEED * dt
                if not p[2] and p[0] + PIPE_W < b.x:
                    p[2] = True
                    self.score += 1
                    sfx("coin", 0.5)
            self.pipes = [p for p in self.pipes if p[0] > -PIPE_W - 10]
            b.vy += GRAVITY * dt
            b.update(dt)            # двигает по vy и крутит анимацию крыльев
            b.angle = max(-25, min(70, b.vy * 0.08))
            for p in self.pipes:
                top = pygame.Rect(p[0], 0, PIPE_W, p[1] - GAP // 2)
                bot = pygame.Rect(p[0], p[1] + GAP // 2, PIPE_W, g.H)
                if circle_rect_overlap(b.x, b.y, b.radius, top) or circle_rect_overlap(b.x, b.y, b.radius, bot):
                    return self.die()
            if b.y + b.radius > g.H - GROUND_H or b.y - b.radius < -40:
                return self.die()
        elif self.state == "dead":
            b.vy += GRAVITY * dt
            b.y = min(g.H - GROUND_H - 16, b.y + b.vy * dt)
            b.angle = min(90, b.angle + 300 * dt)

    def draw_pipe(self, s, rect, cap_y, up):
        pygame.draw.rect(s, (80, 180, 70), rect)
        pygame.draw.rect(s, (130, 220, 100), (rect.x + 8, rect.y, 12, rect.h))
        pygame.draw.rect(s, (40, 110, 40), rect, 3)
        cap = pygame.Rect(rect.x - 6, cap_y, rect.w + 12, 34)
        pygame.draw.rect(s, (90, 195, 80), cap, border_radius=6)
        pygame.draw.rect(s, (40, 110, 40), cap, 3, border_radius=6)

    def draw(self, s):
        g = self.game
        s.blit(self.sky, (0, 0))
        for x, y, _sp, k in self.clouds:
            for dx, dy, r in ((0, 0, 26), (30, 6, 22), (-28, 8, 20), (8, -12, 22)):
                pygame.draw.circle(s, (245, 250, 255), (int(x + dx * k) - 80, int(y + dy * k)), int(r * k))
        for x, cy, _ in self.pipes:
            self.draw_pipe(s, pygame.Rect(int(x), 0, PIPE_W, cy - GAP // 2), cy - GAP // 2 - 34, True)
            self.draw_pipe(s, pygame.Rect(int(x), cy + GAP // 2, PIPE_W, g.H), cy + GAP // 2, False)
        gy = g.H - GROUND_H
        s.fill((222, 200, 130), (0, gy, g.W, GROUND_H))
        s.fill((100, 190, 70), (0, gy, g.W, 22))
        for x in range(-48, g.W + 48, 48):
            pygame.draw.polygon(s, (80, 160, 60), [(x - self.ground, gy), (x + 24 - self.ground, gy), (x + 12 - self.ground, gy + 22)])
        self.parts.draw(s)
        self.bird.draw(s)


def make():
    g = Game("Птичка", size=(540, 960), mode="expand")
    g.push(Play())
    return g


if __name__ == "__main__":
    make().run()
