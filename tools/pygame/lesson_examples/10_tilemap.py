# YfeeCode, урок 10 — developer: @yfeeeee
from pgame import Camera, Game, Scene, TileMap

LEVEL = [
    "                              ",
    "                              ",
    "     o     o                  ",
    "   P      ####      o         ",
    "##########    ################",
]


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.tm = TileMap(LEVEL, tile=48)
        self.coins = self.tm.take("o")
        self.px, self.py = self.tm.take("P")[0]
        self.cam = Camera(self.W, self.H, bounds=(0, 0, self.tm.width, self.tm.height))

    def update(self, dt):
        self.px += 120 * dt
        self.cam.follow(self.px, self.py, dt)
        self.cam.update(dt)

    def draw(self, surf):
        self.tm.draw(surf, self.cam, {"#": (120, 90, 60)})


Game("Карта", size=(540, 960), mode="expand").run(Play())
