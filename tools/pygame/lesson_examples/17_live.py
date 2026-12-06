# YfeeCode, урок 17 — developer: @yfeeeee
import pygame
from pgame import Game, Scene

SPEED = 200
COLOR = (255, 120, 60)


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.x = 0.0

    def update(self, dt):
        self.x = (self.x + SPEED * dt) % self.W

    def draw(self, surf):
        pygame.draw.circle(surf, COLOR, (int(self.x), self.H // 2), 40)


Game("Live Preview", size=(540, 960), mode="expand").run(Play())
