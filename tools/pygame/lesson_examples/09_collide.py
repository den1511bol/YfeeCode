# YfeeCode, урок 9 — developer: @yfeeeee
from pgame import RED, WHITE, YELLOW, Game, Group, Scene, Sprite


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.player = Sprite(x=270, y=800, size=(50, 50), color=YELLOW)
        self.coins = Group()
        for i in range(5):
            self.coins.add(Sprite(x=100 + i * 80, y=790, size=(24, 24), color=RED, shape="circle"))
        self.score = 0
        self.player.vx = 120
        self.bomb = Sprite(x=450, y=800, size=(30, 30), color=WHITE, shape="circle")

    def update(self, dt):
        self.player.update(dt)
        for coin in self.coins.collide(self.player):
            coin.kill()
            self.score += 1
        self.coins.update(dt)
        if self.player.hits_circle(self.bomb):
            self.score = 0

    def draw(self, surf):
        self.coins.draw(surf)
        self.bomb.draw(surf)
        self.player.draw(surf)


Game("Коллизии", size=(540, 960), mode="expand").run(Play())
