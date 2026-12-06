# YfeeCode, урок 12 — developer: @yfeeeee
import pygame
from pgame import Game, Particles, Scene, Sprite, WHITE, YELLOW


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.parts = Particles()
        self.star = Sprite(x=270, y=200, size=(40, 40), color=YELLOW, shape="diamond")
        self.tween(self.star, {"y": 600, "alpha": 120}, 1.5, "out_bounce")
        self.after(0.5, lambda: self.parts.emit(270, 400, 20, color=[YELLOW, WHITE]))

    def update(self, dt):
        self.parts.update(dt)

    def on_tap(self, x, y):
        self.parts.emit(x, y, 20, speed=(40, 220), life=(0.3, 0.8), color=[YELLOW, WHITE], size=(2, 5), gravity=400)
        self.game.shake(12, 0.3)

    def draw(self, surf):
        self.star.draw(surf)
        self.parts.draw(surf)


Game("Эффекты", size=(540, 960), mode="expand").run(Play())
