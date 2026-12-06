# YfeeCode, урок 5 — developer: @yfeeeee
import pygame
from pgame import Game, Scene, YELLOW


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.x, self.y = self.W / 2, self.H / 2

    def update(self, dt):
        self.y += 100 * dt

    def on_tap(self, x, y):
        self.x, self.y = x, y

    def draw(self, surf):
        pygame.draw.circle(surf, YELLOW, (int(self.x), int(self.y)), 30)


Game("Первая сцена", size=(540, 960), mode="expand").run(Play())
