# YfeeCode, урок 7 — developer: @yfeeeee
from pgame import GREEN, Animation, Game, Scene, Sprite, pixel_art, shade


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        a = pixel_art(["..gg..", ".gggg.", "gg..gg"], {"g": GREEN}, 8)
        b = pixel_art(["..gg..", ".gggg.", ".g..g."], {"g": shade(GREEN, 0.7)}, 8)
        self.hero = Sprite(a, 270, 400)
        self.hero.add_anim("run", Animation([a, b], fps=6))
        self.hero.play("run")

    def update(self, dt):
        self.hero.update(dt)
        self.hero.flip_x = int(self.game.time) % 2 == 1

    def draw(self, surf):
        self.hero.draw(surf)


Game("Анимация", size=(540, 960), mode="expand").run(Play())
