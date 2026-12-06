# YfeeCode, урок 15 — developer: @yfeeeee
from pgame import Game, Label, Scene, WHITE, YELLOW, data_get, data_set, record


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.score = 0
        self.best = data_get("lesson_best", 0)
        self.add(Label(lambda: "Счёт: %d" % self.score, (270, 100), 40, WHITE))
        self.add(Label(lambda: "Рекорд: %d" % self.best, (270, 160), 32, YELLOW))

    def on_tap(self, x, y):
        self.score += 1
        if record("lesson_best", self.score):
            self.best = self.score
        data_set("last_score", self.score)


Game("Рекорды", size=(540, 960), mode="expand").run(Play())
