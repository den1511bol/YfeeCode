# YfeeCode, урок 13 — developer: @yfeeeee
from pgame import Game, Scene, Label, WHITE, set_volume, sfx, toggle_mute


class Play(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        set_volume(0.5)
        self.add(Label("Тапни: звук coin", (270, 400), 36, WHITE))

    def on_tap(self, x, y):
        if y < 100:
            toggle_mute()
        else:
            sfx("coin")


Game("Звук", size=(540, 960), mode="expand").run(Play())
