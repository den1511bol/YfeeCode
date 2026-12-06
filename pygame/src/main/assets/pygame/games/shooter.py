# YfeeCode pygame — космический шутер (вид сверху) на pgame — developer: @yfeeeee
"""Шутер: корабль сам стреляет. Веди его пальцем (корабль держится над пальцем, чтобы его было видно); на десктопе стрелки/WASD.
Сбивай врагов, лови бонус «тройной выстрел». Касание врага — минус жизнь. Рекорд хранится в .save.json."""
import math
import random

import pygame

from pgame import (GREEN, ORANGE, PINK, RED, WHITE, YELLOW, CYAN, Game, Group, Label, Particles, Scene, Sprite, clamp, data_get,
                   pixel_art, record, sfx)

# ----- настройки -----
SHIP_SPEED = 520.0     # скорость клавиатурного управления
FIRE_EVERY = 0.2       # секунд между выстрелами
BULLET_SPEED = 820.0
LIVES = 3
SPAWN_START, SPAWN_MIN = 0.9, 0.3   # пауза между врагами: от и до (ускоряется со временем)
FINGER_LIFT = 130      # на сколько пикселей корабль выше пальца
POWER_TIME = 8.0       # длительность тройного выстрела
POWER_CHANCE = 0.12    # шанс бонуса с убитого врага

PAL = {"w": WHITE, "b": (70, 140, 255), "c": CYAN, "r": (240, 80, 70), "y": YELLOW, "g": (120, 130, 150), "p": (200, 90, 230), "o": ORANGE}
SHIP = ["....w....", "...www...", "...wbw...", "..wwbww..", ".wwwbwww.", "wwgwwwgww", "wg.wwwg.w", "r..rwr..r", "...o.o..."]
ENEMY1 = ["pp.....pp", "ppppppppp", "pgwpppwgp", ".ppppppp.", "..p.p.p..", "...p.p..."]
ENEMY2 = ["..rrrrr..", ".rrrrrrr.", "rrwrrrwrr", "rrrrrrrrr", "rr.rrr.rr", ".r.....r."]
BONUS = ["..yy..", ".yyyy.", "yyccyy", "yyccyy", ".yyyy.", "..yy.."]


class Enemy(Sprite):
    def __init__(self, x, kind, speed):
        img = pixel_art(ENEMY2 if kind else ENEMY1, PAL, 5)
        super().__init__(img, x, -40)
        self.vy, self.kind, self.hp = speed * (0.7 if kind else 1.0), kind, 3 if kind else 1
        self.x0, self.t = x, random.uniform(0, 6)
        self.radius = 22
        self.flash = 0.0

    def update(self, dt):
        self.t += dt
        if self.kind == 0:
            self.x = self.x0 + math.sin(self.t * 2) * 60
        super().update(dt)
        self.flash = max(0.0, self.flash - dt)


class Play(Scene):
    bg = (8, 10, 24)

    def on_enter(self):
        g = self.game
        self.ship_img = pixel_art(SHIP, PAL, 5)
        self.bullet_img = pixel_art(["yy", "yy", "yy", "yy", "yy"], {"y": (255, 240, 120)}, 3)
        self.bonus_img = pixel_art(BONUS, PAL, 5)
        self.stars = [[random.uniform(0, g.W), random.uniform(0, g.H), random.uniform(30, 160)] for _ in range(70)]
        self.parts = Particles()
        self.best = data_get("shooter_best", 0)
        self.add(Label(lambda: "Счёт: %d" % self.score, (20, 34), 34, YELLOW, "midleft"))
        self.add(Label(lambda: "Жизни: %d" % self.lives, (g.W - 20, 34), 30, WHITE, "midright",
                       layout=lambda gg: (gg.W - 20, 34)))
        self.restart()

    def restart(self):
        g = self.game
        self.ship = Sprite(self.ship_img, g.W / 2, g.H - 220)
        self.ship.radius = 16
        self.target = [self.ship.x, self.ship.y]
        self.bullets, self.enemies, self.bonuses = Group(), Group(), Group()
        self.score, self.lives, self.t = 0, LIVES, 0.0
        self.fire, self.spawn, self.power, self.inv = 0.0, 1.0, 0.0, 1.5
        self.dead = False
        self.offset = (0, 0)

    def on_touch(self, kind, t):
        if kind == "down":
            self.offset = (self.ship.x - t.x, -FINGER_LIFT if t.y > self.ship.y else self.ship.y - t.y)
        if kind in ("down", "move") and not self.dead:
            self.target = [t.x + self.offset[0], t.y + self.offset[1]]

    def shoot(self):
        sx, sy = self.ship.x, self.ship.y - 30
        shots = (-1, 0, 1) if self.power > 0 else (0,)
        for k in shots:
            b = Sprite(self.bullet_img, sx + k * 16, sy)
            b.vy, b.vx = -BULLET_SPEED, k * 140
            b.radius = 6
            self.bullets.add(b)
        sfx("shoot", 0.25)

    def hit_ship(self):
        if self.inv > 0:
            return
        self.lives -= 1
        self.inv = 1.5
        sfx("hit")
        self.game.shake(12, 0.3)
        self.parts.emit(self.ship.x, self.ship.y, 22, color=[ORANGE, YELLOW, WHITE], gravity=0)
        if self.lives <= 0:
            self.dead = True
            sfx("lose")
            new = record("shooter_best", self.score)
            self.best = max(self.best, self.score)
            self.after(0.6, lambda: self.dialog("Корабль потерян", ("Новый рекорд! " if new else "") + "Счёт: %d" % self.score,
                                                [("Заново", self.restart, GREEN), ("Выход", self.game.quit, RED)]))

    def update(self, dt):
        g, s = self.game, self.ship
        self.parts.update(dt)
        for st in self.stars:
            st[1] = (st[1] + st[2] * dt) % g.H
        if self.dead:
            return
        self.t += dt
        ax, ay = g.axis()
        if ax or ay:
            self.target = [s.x + ax * 200, s.y + ay * 200]
        self.target[0], self.target[1] = clamp(self.target[0], 30, g.W - 30), clamp(self.target[1], 90, g.H - 60)
        k = min(1.0, 16 * dt)                       # плавное следование за пальцем
        s.x += (self.target[0] - s.x) * k
        s.y += (self.target[1] - s.y) * k
        self.inv, self.power = max(0.0, self.inv - dt), max(0.0, self.power - dt)
        self.fire -= dt
        if self.fire <= 0:
            self.fire += FIRE_EVERY
            self.shoot()
        self.spawn -= dt
        if self.spawn <= 0:
            self.spawn = max(SPAWN_MIN, SPAWN_START - self.t * 0.01)
            self.enemies.add(Enemy(random.uniform(40, g.W - 40), random.random() < min(0.45, self.t * 0.01),
                                   random.uniform(140, 200) + self.t * 1.5))
        for grp in (self.bullets, self.enemies, self.bonuses):
            grp.update(dt)
        for b in self.bullets:
            if b.y < -20:
                b.kill()
        for e in self.enemies:
            if e.y > g.H + 40:
                e.kill()
        for b, e in self.bullets.collide_group(self.enemies):
            if not b.alive:
                continue
            b.kill()
            e.hp -= 1
            e.flash = 0.08
            self.parts.emit(b.x, b.y, 4, color=YELLOW, speed=(40, 120), life=(0.1, 0.3))
            if e.hp <= 0 and e.alive:
                e.kill()
                self.score += 10 if e.kind == 0 else 30
                sfx("explode", 0.4)
                self.parts.emit(e.x, e.y, 18, color=[PINK, ORANGE, WHITE], speed=(60, 260))
                if random.random() < POWER_CHANCE:
                    bn = Sprite(self.bonus_img, e.x, e.y)
                    bn.vy = 120
                    self.bonuses.add(bn)
        for e in self.enemies:
            if e.alive and e.hits_circle(s):
                e.kill()
                self.parts.emit(e.x, e.y, 14, color=[PINK, WHITE])
                self.hit_ship()
        for bn in self.bonuses:
            if bn.distance_to(s) < 40:
                bn.kill()
                self.power = POWER_TIME
                sfx("powerup")
            elif bn.y > g.H + 30:
                bn.kill()

    def draw(self, surf):
        for x, y, sp in self.stars:
            c = int(60 + sp)
            surf.fill((c, c, c), (int(x), int(y), 2 if sp < 100 else 3, 2 if sp < 100 else 3))
        self.bullets.draw(surf)
        for e in self.enemies:
            e.alpha = 140 if e.flash > 0 else 255
        self.enemies.draw(surf)
        self.bonuses.draw(surf)
        if not self.dead and not (self.inv > 0 and int(self.inv * 14) % 2):
            self.ship.draw(surf)
            if self.t % 0.12 < 0.06:
                pygame.draw.polygon(surf, ORANGE, [(self.ship.x - 8, self.ship.y + 26), (self.ship.x + 8, self.ship.y + 26),
                                                   (self.ship.x, self.ship.y + 44)])
        self.parts.draw(surf)
        if self.power > 0:
            pygame.draw.rect(surf, CYAN, (20, 62, int(200 * self.power / POWER_TIME), 8), border_radius=4)


def make():
    g = Game("Шутер", size=(540, 960), mode="expand")
    g.push(Play())
    return g


if __name__ == "__main__":
    make().run()
