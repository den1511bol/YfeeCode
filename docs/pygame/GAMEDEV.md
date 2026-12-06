<!-- YfeeCode pygame — developer: @yfeeeee -->
# Игры на pygame: справочник `pgame`

`pgame` — мини-движок поверх pygame (чистый Python, без numpy), лежит рядом с `pgkit.py` в `assets/pygame/`. Работает в процессе `:pygame` на телефоне
(касания, Back) и на десктопе (мышь, стрелки/WASD, пробел, Esc). Готовые игры-шаблоны: `assets/pygame/games/` (snake, flappy, platformer, shooter,
breakout). Список имён для подсказок: `docs/pygame/pgame_api.txt`.

## Игра за 30 строк

```python
import pygame
from pgame import Game, Scene, Label, Joystick, Particles, YELLOW

class Play(Scene):
    def on_enter(self):                                   # сцену открыли
        self.x, self.y, self.score = self.W / 2, self.H / 2, 0
        self.joy = self.add(Joystick())                   # плавающий джойстик (на ПК — стрелки)
        self.add(Label(lambda: "Счёт: %d" % self.score, (20, 40), 36, YELLOW, "midleft"))
        self.parts = Particles()
        self.every(1.0, lambda: setattr(self, "score", self.score + 1))   # таймер

    def update(self, dt):                                 # каждый кадр, dt в секундах
        jx, jy = self.joy.value
        self.x += jx * 300 * dt
        self.y += jy * 300 * dt
        self.parts.emit(self.x, self.y, 1, color=YELLOW, life=(0.2, 0.4), speed=(10, 40))
        self.parts.update(dt)

    def on_tap(self, x, y):                               # короткое касание
        self.parts.emit(x, y, 20, color=[YELLOW, (255, 120, 60)], gravity=300)

    def draw(self, s):
        pygame.draw.circle(s, (90, 200, 255), (int(self.x), int(self.y)), 26)
        self.parts.draw(s)

Game("Моя игра", size=(540, 960), mode="expand").run(Play())
```

`Game.run()` сам вызывает `pygame.event.get()` и `pygame.display.flip()` каждый кадр и не глотает `BaseException`, поэтому горячий перезапуск
(Live Preview) работает. Запуск скрипта: cwd, `sys.path[0]` и `pgame.project_dir()` = папка скрипта, так что можно делить игру на файлы
(`import level1`) и класть картинки/звуки в `assets/` рядом.

## Экран и цикл

* `Game(title, size=(540, 960), mode="letterbox"|"expand", fps=60, bg, window=(480, 800), show_fps=False, pause_on_blur=True)`.
  Всё рисуется на виртуальном экране `Game.W x Game.H` и масштабируется на любой экран; касания пересчитываются в виртуальные координаты.
  `letterbox` держит пропорции (чёрные поля), `expand` фиксирует ширину и растягивает высоту под экран (рисуй относительно `self.W`/`self.H`).
* FPS-оверлей: `show_fps=True`, F3 на ПК, 5 быстрых касаний в левом верхнем углу.
* Пауза включается при потере фокуса (и в PiP тоже), возврат фокуса или касание снимает. Игровые таймеры и твины на паузе стоят.
* Back/Escape: `Scene.on_back()` вернул `True` — обработано (меню паузы), иначе сцена закрывается; на последней сцене игра завершается.
* Стек сцен: `game.push(s)`, `game.pop()`, `game.replace(s)`. `Scene.transparent = True` рисует сцену под ней (оверлей-меню).
* Для тестов: `game.run(frames=300, hook=lambda g, n: ..., fixed_dt=1/60)`, `game.fake_touch("down", x, y, id)`, `game.screenshot("a.png")`.

## Ввод

| Событие | Где |
|---|---|
| `on_touch(kind, t)`, kind = down/move/up | касание не на виджете; `t.x t.y t.dx t.dy t.id t.dist` |
| `on_tap(x, y)` | палец не сдвинулся и отпущен быстро |
| `on_swipe(direction, t)` | `"left" "right" "up" "down"` |
| `on_key(key, down)`, `game.axis()`, `game.key_down(k)` | клавиатура на ПК |
| `game.touches`, `game.touch_count`, `game.pointer` | опрос текущих касаний |

Мультитач: касание «прилипает» к виджету, который его захватил (джойстик левым пальцем, кнопка A правым). Виджеты проверяются сверху вниз,
модальный `Dialog` забирает всё на себя.

## Сенсорное управление

```python
self.joy = self.add(Joystick(zone=None, radius=70, floating=True))     # zone — Rect, где он появляется (по умолчанию левая нижняя половина)
self.a = self.add(TouchButton("A", (0, 0), 56, GREEN, key=pygame.K_SPACE, layout=lambda g: (g.W - 90, g.H - 110)))
self.pad = self.add(DPad((120, 800), 170))
# в update: self.joy.value -> (x, y), self.a.down / self.a.pressed / self.a.released, self.pad.value
```

`layout=lambda g: ...` пересчитывается каждый кадр: положение подстраивается под экран. На ПК джойстик/крестовина понимают стрелки и WASD,
кнопка — `key=`.

## Спрайты, анимации, группы

```python
img = pixel_art(["..rr..", ".rrrr.", "rrwwrr"], {"r": RED, "w": WHITE}, 6)    # «пиксель-арт» из строк, без файлов
hero = Sprite(img, 100, 100); hero.vx = 80
hero.add_anim("run", Animation.from_sheet(load_image("run.png"), 32, 32, fps=12)); hero.play("run")
enemies = Group(); enemies.add(Sprite(x=300, y=0, size=(30, 30), color=RED, shape="circle"))
enemies.update(dt); enemies.draw(surf, cam)
for bullet, enemy in bullets.collide_group(enemies): enemy.kill()           # kill() — убрать после update
```

`Sprite.x/y` — центр. `angle` по часовой, `scale`, `alpha`, `flip_x`, `z` (порядок в `Group.draw`), `hit` (доля хитбокса, 0.8 = меньше картинки),
`radius` (для `hits_circle`). `load_image(name, size, color)` ищет файл в папке проекта, `assets/`, `assets/images`; нет файла, нет `pygame.image`
или ошибка — цветная заглушка с крестиком (игра не падает).

## Карта тайлов и физика платформера

```python
LEVEL = ["", "      oo", "  P  ####", "#########"]                  # # твёрдый, _ низкая ступенька, остальное — твои символы
tm = TileMap(LEVEL, tile=48)
coins = tm.take("o")                                                 # центры монет в пикселях, символ стёрт с карты
x, y = tm.take("P")[0]
body = Body(x - 15, y - 20, 30, 44, jump_speed=830)                  # x y — ЛЕВЫЙ ВЕРХНИЙ угол
# каждый кадр:
body.vx = joy.value[0] * 300
if a.pressed: body.jump()          # койот-время 0.1 с и буфер нажатия 0.12 с
if not a.down: body.cut_jump()     # отпустил кнопку — прыжок ниже
body.update(tm, dt)                # on_ground, hit_wall, hit_ceiling, just_jumped, just_landed
cam.follow(*body.center, dt); tm.draw(surf, cam, {"#": dirt_surface})
```

Ступеньки: тайлы из `partial` (`{"_": 0.5}`) ниже полной клетки, `Body` поднимается на препятствие до `step` пикселей (по умолчанию 0.55 клетки)
без прыжка. Скорость не ограничена: шаги дробятся, тело не пролетает сквозь стену. Коллизии без карты: `rects_overlap`, `circles_overlap`,
`circle_rect_overlap`, `point_in_rect`.

## Камера, частицы, твины, таймеры

```python
cam = Camera(g.W, g.H, bounds=(0, -9999, tm.width, 9999))   # bounds не даёт выйти за карту; карта меньше экрана — по центру
cam.follow(px, py, dt, speed=6); cam.shake(10, 0.3); cam.update(dt); sx, sy = cam.apply(wx, wy)
parts.emit(x, y, 20, speed=(40, 220), life=(0.3, 0.8), color=[YELLOW, WHITE], size=(2, 5), gravity=400, angle=(200, 340))
self.tween(sprite, {"x": 300, "alpha": 0}, 0.6, "out_back", on_done=sprite.kill)
self.after(2.0, self.next_level); self.every(0.5, self.spawn, times=10)
game.shake(12, 0.3)                                          # тряска всего экрана
```

Easing: `linear in_quad out_quad in_out_quad in_cubic out_cubic in_out_cubic in_sine out_sine in_out_sine in_back out_back in_bounce out_bounce out_elastic`.

## Интерфейс

`Label(text|функция, pos, size, color, anchor)`, `Button(text, (x, y, w, h), on_click, color=GREEN, key=None)`, `ProgressBar(rect, value|функция)`,
`Panel(rect, title=...)`, `self.dialog("Заголовок", "Текст", [("Да", fn, GREEN), ("Нет", None, RED)])`. Зелёные кнопки — принять/купить, красные —
отклонить/отмена. Текст русский: `pygame.font` (freesansbold с кириллицей) через `pgkit.get_font`; если шрифта нет — запасной битмап-шрифт,
кириллица пишется транслитом. Свой текст: `draw_text(surf, "Привет\nмир", (x, y), 28, WHITE, "center", shadow=BLACK, maxw=400)`.

## Звук и сохранения

* `sfx("coin")`, `sfx("jump", 0.5)`: если файла `coin.wav/ogg` нет, играет встроенный «8-бит» пресет (`coin jump hit shoot explode lose win click bounce
  eat powerup`). Без аудио всё молчит и не падает. `music("theme.ogg")`, `stop_music()`, `set_volume(0.5)`, `toggle_mute()`.
* `data_set("best", 10)`, `data_get("best", 0)`, `record("snake_best", score)` (True — новый рекорд), `load_data()`/`save_data()`. Файл
  `.save.json` в папке проекта; битый или недоступный файл игру не роняет.

## Как устроены шаблоны

Каждая игра: настройки в начале файла, `class Play(Scene)`, `make()` возвращает `Game`, внизу `if __name__ == "__main__": make().run()`.
Спрайты нарисованы кодом (`pixel_art`), внешних файлов нет. Положи игру в свою папку проекта и меняй числа в блоке «настройки».

| Игра | Управление | Что показывает |
|---|---|---|
| `snake.py` | свайпы | сетка, очередь поворотов, рекорд |
| `flappy.py` | тап | анимация, параллакс, труба-коллизии круг/прямоугольник |
| `platformer.py` | джойстик + A | `TileMap`, `Body`, камера, враги, монеты, шипы |
| `shooter.py` | палец ведёт корабль | `Group`, автострельба, бонус, частицы |
| `breakout.py` | палец по горизонтали | шаг физики, отскок от платформы под углом |

## Проверка

`python3 tools/pygame/gamedev_check.py [--shots DIR]` (нужен `pip install pygame-ce==2.5.8`): unit-тесты `pgame`, каждую игру играет бот через настоящие
события касаний на 480x800 и 1080x2400, те же игры без шрифта/картинок/звука, контекст проекта и горячий перезапуск в `pg_runner`. Входит в
`tools/pygame/local_check.py`.

## Ограничения сборки

Нет `numpy`, `pygame.freetype`, `pygame.midi`; есть `pygame.font`, `pygame.image`, `pygame.mixer`. `pgame` написан только на них; в игровом коде
не используй `pygame.surfarray`, `pygame.sndarray`, `pygame.freetype` (на телефоне они недоступны).
