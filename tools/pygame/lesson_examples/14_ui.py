# YfeeCode, урок 14 — developer: @yfeeeee
from pgame import GREEN, RED, WHITE, Button, Game, Label, ProgressBar, Scene


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.n = 0
        self.add(Label(lambda: "Счёт: %d" % self.n, (270, 100), 40, WHITE))
        self.add(ProgressBar((60, 160, 420, 30), lambda: min(self.n / 10, 1)))
        self.add(Button("Плюс", (140, 300, 260, 80), self.plus, GREEN))
        self.add(Button("Сброс", (140, 420, 260, 80), self.ask, RED))

    def plus(self):
        self.n += 1

    def ask(self):
        self.dialog("Сброс", "Обнулить счёт?", [("Да", self.reset, GREEN), ("Нет", None, RED)])

    def reset(self):
        self.n = 0


Game("Интерфейс", size=(540, 960), mode="expand").run(Play())
