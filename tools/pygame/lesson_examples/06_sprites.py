# YfeeCode, урок 6 — developer: @yfeeeee
from pgame import RED, WHITE, Game, Group, Scene, Sprite, pixel_art


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        img = pixel_art(["..rr..", ".rrrr.", "rrwwrr", ".rrrr."], {"r": RED, "w": WHITE}, 8)
        self.hero = Sprite(img, 100, 300)
        self.hero.vx = 80
        self.enemies = Group()
        self.enemies.add(Sprite(x=300, y=100, size=(40, 40), color=RED, shape="circle"))

    def update(self, dt):
        self.hero.update(dt)
        self.enemies.update(dt)

    def draw(self, surf):
        self.hero.draw(surf)
        self.enemies.draw(surf)


Game("Спрайты", size=(540, 960), mode="expand").run(Play())
