# YfeeCode, урок 11 — developer: @yfeeeee
import pygame
from pgame import GREEN, Body, Game, Joystick, Scene, TileMap, TouchButton, YELLOW

LEVEL = [
    "                    ",
    "                    ",
    "   P                ",
    "###########  #######",
]


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.tm = TileMap(LEVEL, tile=48)
        x, y = self.tm.take("P")[0]
        self.body = Body(x - 15, y - 20, 30, 44, jump_speed=830)
        self.joy = self.add(Joystick())
        self.a = self.add(TouchButton("A", (0, 0), 56, GREEN, key=pygame.K_SPACE, layout=lambda g: (g.W - 90, g.H - 110)))

    def update(self, dt):
        self.body.vx = self.joy.value[0] * 300
        if self.a.pressed:
            self.body.jump()
        if not self.a.down:
            self.body.cut_jump()
        self.body.update(self.tm, dt)

    def draw(self, surf):
        self.tm.draw(surf, None, {"#": (120, 90, 60)})
        pygame.draw.rect(surf, YELLOW, (int(self.body.x), int(self.body.y), 30, 44))


Game("Платформер", size=(540, 960), mode="expand").run(Play())
