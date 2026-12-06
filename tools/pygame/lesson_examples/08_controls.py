# YfeeCode, урок 8 — developer: @yfeeeee
import pygame
from pgame import GREEN, Game, Joystick, Scene, TouchButton, YELLOW


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.x, self.y, self.r = self.W / 2, self.H / 2, 30
        self.joy = self.add(Joystick())
        self.btn = self.add(TouchButton("A", (0, 0), 56, GREEN, layout=lambda g: (g.W - 90, g.H - 110)))

    def update(self, dt):
        jx, jy = self.joy.value
        self.x += jx * 300 * dt
        self.y += jy * 300 * dt
        if self.btn.pressed:
            self.r += 5

    def draw(self, surf):
        pygame.draw.circle(surf, YELLOW, (int(self.x), int(self.y)), self.r)


Game("Управление", size=(540, 960), mode="expand").run(Play())
