# YfeeCode pygame — платформер на pgame — developer: @yfeeeee
"""Платформер: тайловая карта из ASCII, физика с прыжком и ступеньками, монеты, враги, шипы, флаг в конце.
Управление: плавающий джойстик слева (двигай где угодно в левой части экрана) и кнопка A справа. На десктопе: стрелки/WASD + пробел.
Прыгни на врага сверху, чтобы победить его. Лучшее время хранится в .save.json."""
import math

import pygame

from pgame import (BLACK, GREEN, RED, WHITE, YELLOW, Body, Camera, Game, Group, Joystick, Label, Particles, Scene, Sprite, TileMap,
                   TouchButton, circles_overlap, data_get, mix, pixel_art, record, sfx)

# ----- настройки -----
TILE = 48
SPEED = 300.0          # скорость бега, пикс/с
ACCEL = 14.0           # как быстро набираем скорость
JUMP = 830.0           # сила прыжка
LIVES = 3
ENEMY_SPEED = 90.0
SKY_TOP, SKY_BOTTOM = (90, 150, 230), (190, 225, 250)
HUD_SAFE = 130         # сколько места снизу оставить под кнопки: нижний край уровня поднимается над ними

# Уровень: # земля, _ низкая ступенька, o монета, E враг, ^ шипы, P старт, F финиш (дальше пусто)
LEVEL = [
    "",
    "",
    "",
    "",
    "",
    "",
    "                                 oooo",
    "                                 ####",
    "                      ooo  ooo",
    "                           ###          oo     oo ooo        o   #",
    "           #_  ooo                      ##        ###           ##",
    "  P      _###     E           ^       E                E ^^    ###  ooo F",
    "######################   #####################    ##########   #############",
    "######################   #####################    ##########   #############",
]

PAL = {"h": (240, 90, 70), "s": (255, 210, 170), "b": (60, 90, 220), "k": (30, 30, 40), "w": (255, 255, 255), "d": (40, 60, 150)}
HERO_A = ["..hhhh..", ".hhhhhh.", ".sskskk.", ".ssssss.", "..bbbb..", ".sbbbbs.", ".sbbbbs.", "..bbbb..", "..d..d..", ".dd..dd."]
HERO_B = ["..hhhh..", ".hhhhhh.", ".sskskk.", ".ssssss.", "..bbbb..", "ssbbbbss", "..bbbb..", "..bbbb..", "..dd.d..", "...d.dd."]
FOE = ["..gggg..", ".gggggg.", "gwkggwkg", "gggggggg", "gggggggg", ".gg..gg.", "gg....gg"]
COIN = ["..yy..", ".yYYy.", "yYyyYy", "yYyyYy", ".yYYy.", "..yy.."]
HEART = [".rr.rr.", "rrrrrrr", "rrrrrrr", ".rrrrr.", "..rrr..", "...r..."]


class Walker(Sprite):
    """Враг: ходит туда-сюда, разворачивается у стены и у края."""

    def __init__(self, x, y, img):
        super().__init__(img, x, y)
        self.body = Body(x - 17, y - 17, 34, 34, step=0)
        self.dir = -1

    def think(self, tm, dt):
        b = self.body
        b.vx = self.dir * ENEMY_SPEED
        b.update(tm, dt)
        if b.hit_wall:
            self.dir = -b.hit_wall
        elif b.on_ground:
            fx = b.x + (b.w + 8 if self.dir > 0 else -8)
            if not tm.is_solid_at(fx, b.y + b.h + 6):
                self.dir = -self.dir
        self.x, self.y = b.center
        self.flip_x = self.dir > 0


class Play(Scene):
    bg = None

    def on_enter(self):
        g = self.game
        self.tm = TileMap(LEVEL, TILE)
        self.imgs = {"hero": [pixel_art(HERO_A, PAL, 5), pixel_art(HERO_B, PAL, 5)],
                     "foe": pixel_art(FOE, {"g": (110, 190, 80), "w": WHITE, "k": BLACK}, 5),
                     "coin": pixel_art(COIN, {"y": (255, 200, 40), "Y": (255, 240, 140)}, 5),
                     "heart": pixel_art(HEART, {"r": RED}, 4)}
        t = TILE
        self.dirt = pygame.Surface((t, t))
        self.dirt.fill((120, 84, 56))
        for i in range(6):
            self.dirt.fill((100, 68, 44), ((i * 17) % t, (i * 29) % t, 8, 6))
        self.spikes = [pygame.Rect(x * t + 4, y * t + t // 2, t - 8, t // 2) for x, y in self.tm.find("^")]
        for x, y in self.tm.find("^"):
            self.tm.set(x, y, " ")
        self.start = self.tm.take("P")[0]
        self.goal = self.tm.take("F")[0]
        self.coin_pos = self.tm.take("o")
        self.foe_pos = self.tm.take("E")
        self.cam = Camera(g.W, g.H, bounds=(0, -9999, self.tm.width, 9999))
        self.parts = Particles()
        self.joy = self.add(Joystick(radius=70))
        self.btn = self.add(TouchButton("A", (0, 0), 56, GREEN, key=pygame.K_SPACE, layout=lambda gg: (gg.W - 92, gg.H - 110)))
        self.add(Label(lambda: "Монеты %d/%d" % (self.coins, self.total), (20, 34), 30, YELLOW, "midleft"))
        self.best = data_get("platformer_best_time")
        self.restart()

    def restart(self):
        self.lives, self.coins, self.time, self.over = LIVES, 0, 0.0, False
        self.total = len(self.coin_pos)
        self.coins_g = Group(*[Sprite(self.imgs["coin"], x, y) for x, y in self.coin_pos])
        for i, c in enumerate(self.coins_g):
            c.base_y, c.phase = c.y, i * 0.7
            c.radius = 16
        self.foes = Group(*[Walker(x, y, self.imgs["foe"]) for x, y in self.foe_pos])
        self.respawn()

    def respawn(self):
        x, y = self.start
        self.body = Body(x - 15, y + TILE / 2 - 44, 30, 44, jump_speed=JUMP)
        self.hero = Sprite(self.imgs["hero"][0], x, y)
        self.inv, self.face, self.walk = 1.2, 1, 0.0
        self.cam.look_at(x, y)

    def on_key(self, key, down):
        if key in (pygame.K_UP, pygame.K_w) and down:
            self.body.jump()

    def hurt(self):
        if self.inv > 0 or self.over:
            return
        self.lives -= 1
        sfx("hit")
        self.game.shake(10, 0.3)
        self.cam.shake(10, 0.3)
        self.parts.emit(*self.body.center, 20, color=[RED, WHITE], gravity=600)
        if self.lives <= 0:
            self.after(0.4, lambda: self.dialog("Игра окончена", "Монеты: %d из %d" % (self.coins, self.total),
                                                [("Заново", self.restart, GREEN), ("Выход", self.game.quit, RED)]))
            self.over = True    # управление выключено до выбора в диалоге
        else:
            self.respawn()

    def win(self):
        self.over = True
        sfx("win")
        new = record("platformer_best_time", round(self.time, 1), higher=False)
        self.best = data_get("platformer_best_time")
        self.parts.emit(*self.goal, 40, color=[YELLOW, WHITE, GREEN], gravity=300)
        self.after(0.6, lambda: self.dialog("Уровень пройден!", "Время: %.1f с%s\nМонеты: %d из %d" % (
            self.time, "  (рекорд!)" if new else "", self.coins, self.total), [("Ещё раз", self.restart, GREEN), ("Выход", self.game.quit, RED)]))

    def update(self, dt):
        b, tm = self.body, self.tm
        self.parts.update(dt)
        self.cam.update(dt)
        for f in self.foes:
            f.think(tm, dt)
        for c in self.coins_g:
            c.phase += dt * 4
            c.y = c.base_y + math.sin(c.phase) * 4
        if self.over:
            return
        self.time += dt
        self.inv = max(0.0, self.inv - dt)
        jx = self.joy.value[0]
        b.vx += (jx * SPEED - b.vx) * min(1.0, ACCEL * dt)
        if self.btn.pressed:
            b.jump()
        if not self.btn.down:
            b.cut_jump(0.5)
        if b.update(tm, dt):
            sfx("jump", 0.5)
        if abs(jx) > 0.2:
            self.face = 1 if jx > 0 else -1
        self.walk += abs(b.vx) * dt * 0.03
        self.hero.image = self.imgs["hero"][int(self.walk) % 2 if b.on_ground and abs(b.vx) > 20 else 0]
        self.hero.flip_x = self.face < 0
        self.hero.x, self.hero.y = b.center[0], b.center[1] + 2
        self.hero.alpha = 120 if self.inv > 0 and int(self.inv * 12) % 2 else 255
        pr = b.rect
        for c in list(self.coins_g):
            if circles_overlap(b.center[0], b.center[1], 24, c.x, c.y, 16):
                c.kill()
                self.coins += 1
                sfx("coin", 0.6)
                self.parts.emit(c.x, c.y, 8, color=[YELLOW, WHITE], speed=(40, 140), life=(0.2, 0.5))
        for f in list(self.foes):
            if f.body.rect.colliderect(pr):
                if b.vy > 100 and pr.bottom < f.body.rect.centery + 8:
                    f.kill()
                    b.vy = -520.0
                    sfx("bounce")
                    self.parts.emit(f.x, f.y, 14, color=[(110, 190, 80), WHITE], gravity=500)
                else:
                    self.hurt()
        if any(sp.colliderect(pr) for sp in self.spikes) or b.y > tm.height + 200:
            self.hurt()
        if circles_overlap(b.center[0], b.center[1], 26, self.goal[0], self.goal[1], 30):
            self.win()
        self.cam.follow(b.center[0] + self.face * 60, b.center[1], dt, 6)
        self.cam.y = min(self.cam.y, tm.height + HUD_SAFE - self.game.H)   # нижний край уровня над кнопками
        self.groups_update(dt)

    def groups_update(self, dt):
        self.coins_g.items = [c for c in self.coins_g.items if c.alive]
        self.foes.items = [f for f in self.foes.items if f.alive]

    def draw_world(self, s):
        g, cam, tm = self.game, self.cam, self.tm
        # далёкие холмы с параллаксом (основание на линии земли)
        ground = cam.apply(0, 12 * TILE)[1]
        for k, (col, hgt, speed) in enumerate((((120, 165, 200), 300, 0.15), ((95, 160, 140), 200, 0.35))):
            for x in range(-240, g.W + 240, 150):
                wx = x - (cam.x * speed) % 150
                pygame.draw.circle(s, col, (int(wx), int(ground + 30 + k * 15)), hgt // 2 + (int(x // 150) % 3) * 20)
        tm.draw(s, cam, {"#": self.dirt, "_": self.dirt})
        t = TILE
        for cy in range(tm.rows_n):                        # травяная полоска сверху земли
            for cx in range(int(cam.x // t), int((cam.x + g.W) // t) + 2):
                if tm.get(cx, cy) == "#" and tm.get(cx, cy - 1) in " o":
                    x, y = cam.apply(cx * t, cy * t)
                    s.fill((90, 190, 80), (int(x), int(y), t, 10))
                    s.fill((130, 220, 110), (int(x), int(y), t, 4))
                elif tm.get(cx, cy) == "_":
                    x, y = cam.apply(cx * t, cy * t + t // 2)
                    s.fill((90, 190, 80), (int(x), int(y), t, 8))
        below = cam.apply(0, tm.height)[1]
        if below < g.H:
            s.fill((100, 68, 44), (0, int(below), g.W, g.H))
        for sp in self.spikes:
            x, y = cam.apply(sp.x, sp.y)
            for i in range(3):
                pygame.draw.polygon(s, (200, 205, 215), [(x + i * sp.w / 3, y + sp.h), (x + (i + 0.5) * sp.w / 3, y), (x + (i + 1) * sp.w / 3, y + sp.h)])
        gx, gy = cam.apply(*self.goal)
        pygame.draw.line(s, WHITE, (gx, gy + 24), (gx, gy - 54), 4)
        pygame.draw.polygon(s, RED, [(gx + 2, gy - 54), (gx + 40, gy - 40), (gx + 2, gy - 26)])
        self.coins_g.draw(s, cam)
        self.foes.draw(s, cam)
        self.hero.draw(s, cam)
        self.parts.draw(s, cam)

    def draw(self, s):
        g = self.game
        for y in range(0, g.H, 8):
            s.fill(mix(SKY_TOP, SKY_BOTTOM, y / g.H), (0, y, g.W, 8))
        self.draw_world(s)
        for i in range(self.lives):
            s.blit(self.imgs["heart"], (g.W - 40 - i * 40, 18))


def make():
    g = Game("Платформер", size=(540, 960), mode="expand")
    g.push(Play())
    return g


if __name__ == "__main__":
    make().run()
