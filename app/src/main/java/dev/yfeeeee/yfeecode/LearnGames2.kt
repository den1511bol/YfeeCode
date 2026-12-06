// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

fun gamesLessons2(): List<Lesson> = listOf(
    Lesson("Спрайты и картинки", "Sprite это объект с картинкой, положением и скоростью. x и y у него центр. Нет картинки: рисуется цветная фигура (rect, circle, tri, diamond). Group хранит много спрайтов.\n>img = pixel_art([\"..rr..\", \".rrrr.\", \"rrwwrr\", \".rrrr.\"], {\"r\": RED, \"w\": WHITE}, 8)\n>self.hero = Sprite(img, 100, 300)\n>self.hero.vx = 80\n>self.enemies = Group()\n>self.enemies.add(Sprite(x=300, y=100, size=(40, 40), color=RED, shape=\"circle\"))\n>self.hero.update(dt)\n>self.hero.draw(surf)\npixel_art превращает строки в картинку: буква это цвет из палитры, точка это пустота. Файл можно взять через load_image(\"hero.png\", (64, 64)); нет файла: цветная заглушка, игра не падает. sprite.kill() помечает спрайт мёртвым, Group уберёт его после update.", listOf(
        choice("Что значат x и y у Sprite?", "Центр спрайта", "Левый верхний угол", "Скорость"),
        choice("Что сделает load_image, если файла нет?", "Вернёт цветную заглушку, игра не упадёт", "Выбросит ошибку и остановит игру", "Вернёт пустоту"),
        choice("Что делает sprite.kill()?", "Помечает мёртвым, Group уберёт после update", "Рисует спрайт", "Сбрасывает скорость"),
        choice("Что делает pixel_art?", "Собирает картинку из строк и палитры", "Загружает файл", "Играет звук"),
        gap("Дополни: создай спрайт из картинки", "hero = ___(img, 100, 300)", "Sprite", "Group|Scene"),
        gap("Дополни: группа спрайтов", "enemies = ___()", "Group", "Sprite|Scene"),
        gap("Дополни: скорость по x", "hero.___ = 80", "vx", "vz|speedx"),
        fix("Исправь: скорость задаём знаком =", "self.hero.vx == 80", "self.hero.vx = 80"),
        fix("Исправь: draw нужен холст surf", "self.hero.draw()", "self.hero.draw(surf)"),
        build("Добавь врага в группу", "self.enemies.add|(|enemy|)", "kill|draw"),
        build("Обнови героя", "self.hero.update|(|dt|)", "draw|surf"),
        type("Нарисуй героя на surf", "self.hero.draw(surf)"),
        type("Создай героя из картинки img в точке 100, 300", "hero = Sprite(img, 100, 300)")
    )),
    Lesson("Анимации", "Анимация это список кадров, которые меняются с заданным fps. Кадры можно нарисовать pixel_art или нарезать из спрайтшита: Animation.from_sheet(load_image(\"run.png\"), 32, 32, fps=12).\n>a = pixel_art([\"..gg..\", \".gggg.\", \"gg..gg\"], {\"g\": GREEN}, 8)\n>self.hero.add_anim(\"run\", Animation([a, b], fps=6))\n>self.hero.play(\"run\")\n>self.hero.update(dt)\n>self.hero.flip_x = int(self.game.time) % 2 == 1\nadd_anim кладёт анимацию под именем, play включает её. update(dt) переключает кадры. flip_x зеркалит спрайт, чтобы герой смотрел влево.", listOf(
        choice("Из чего состоит Animation?", "Из списка кадров и скорости fps", "Из одного кадра", "Из звука"),
        choice("Что делает sprite.play(\"run\")?", "Включает анимацию run", "Удаляет анимацию", "Рисует кадр на экране"),
        choice("Что делает Animation.from_sheet?", "Режет спрайтшит на кадры", "Склеивает звуки", "Двигает спрайт"),
        choice("Как отзеркалить спрайт?", "flip_x = True", "mirror = True", "angle = -1"),
        gap("Дополни: добавь анимацию", "hero.___(\"run\", Animation([a, b], fps=6))", "add_anim", "play|add"),
        gap("Дополни: включи анимацию", "hero.___(\"run\")", "play", "add_anim|stop"),
        gap("Дополни: скорость кадров", "Animation([a, b], ___=6)", "fps", "speed|dt"),
        fix("Исправь: имя анимации это строка", "self.hero.play(run)", "self.hero.play(\"run\")"),
        fix("Исправь: кадры передают списком", "Animation(a, b, fps=6)", "Animation([a, b], fps=6)"),
        build("Включи анимацию run", "self.hero.play|(|\"run\"|)", "add_anim|stop"),
        type("Отзеркаль героя", "self.hero.flip_x = True"),
        type("Обнови героя", "self.hero.update(dt)")
    )),
    Lesson("Джойстик и кнопки", "Joystick появляется под пальцем и даёт value: пару (x, y) от -1 до 1. На ПК он понимает стрелки и WASD. TouchButton это круглая кнопка: down держат, pressed сработало в этом кадре, released отпустили.\n>self.joy = self.add(Joystick())\n>self.btn = self.add(TouchButton(\"A\", (0, 0), 56, GREEN, layout=lambda g: (g.W - 90, g.H - 110)))\n>jx, jy = self.joy.value\n>self.x += jx * 300 * dt\n>if self.btn.pressed:\nlayout=lambda g: ... каждый кадр пересчитывает положение под размер экрана. Джойстик левым пальцем и кнопка правым работают одновременно (мультитач). Есть ещё крестовина DPad(pos, size) со значениями -1, 0, 1.", listOf(
        choice("Какие значения у joy.value?", "От -1 до 1 по x и по y", "От 0 до 255", "Только 0 и 1"),
        choice("Чем pressed отличается от down?", "pressed: нажали в этом кадре; down: держат", "Это одно и то же", "pressed: отпустили"),
        choice("Зачем layout=lambda g: ... у кнопки?", "Положение подстраивается под размер экрана", "Кнопка исчезает", "Кнопка мигает"),
        choice("Что вернёт DPad.value?", "Пару из -1, 0 или 1", "Одно число", "Список кнопок"),
        gap("Дополни: добавь джойстик", "self.joy = self.add(___())", "Joystick", "Button|Label"),
        gap("Дополни: прочитай джойстик", "jx, jy = self.joy.___", "value", "pos|axis"),
        gap("Дополни: кнопка нажата в этом кадре", "if self.btn.___:", "pressed", "move|vx"),
        fix("Исправь: value это поле, а не функция", "jx, jy = self.joy.value()", "jx, jy = self.joy.value"),
        fix("Исправь: сдвиг должен зависеть от dt", "self.x += jx * 300", "self.x += jx * 300 * dt"),
        build("Сдвинь x по джойстику", "self.x|+=|jx|*|300|*|dt", "-=|/"),
        build("Добавь джойстик на сцену", "self.joy|=|self.add|(|Joystick()|)", "Label|Button"),
        type("Прочитай джойстик в jx и jy", "jx, jy = self.joy.value"),
        type("Если кнопка нажата в этом кадре", "if self.btn.pressed:")
    )),
    Lesson("Коллизии", "Коллизия это пересечение объектов. У Group есть collide(sprite): все спрайты группы, пересекающие sprite. collide_group(other) даёт пары (a, b). Круги проверяет hits_circle.\n>self.player = Sprite(x=270, y=800, size=(50, 50), color=YELLOW)\n>for coin in self.coins.collide(self.player):\n>    coin.kill()\n>    self.score += 1\n>if self.player.hits_circle(self.bomb):\n>    self.score = 0\nБез спрайтов: rects_overlap(a, b), circles_overlap(x1, y1, r1, x2, y2, r2), circle_rect_overlap(cx, cy, r, rect), point_in_rect(px, py, rect). Хитбокс можно уменьшить: sprite.hit = 0.8 (80 процентов картинки), так игра честнее.", listOf(
        choice("Что вернёт group.collide(sprite)?", "Все спрайты группы, пересекающие sprite", "Число спрайтов", "Только первый спрайт"),
        choice("Что вернёт collide_group(other)?", "Пары (a, b) пересечений двух групп", "Список цветов", "True или False"),
        choice("Когда лучше hits_circle?", "Для круглых объектов", "Для звука", "Для текста"),
        choice("Что делает sprite.hit = 0.8?", "Делает хитбокс меньше картинки", "Ускоряет спрайт", "Скрывает спрайт"),
        gap("Дополни: спрайты, пересекающие игрока", "for coin in self.coins.___(self.player):", "collide", "kill|update"),
        gap("Дополни: пересечение кругов", "if self.player.___(self.bomb):", "hits_circle", "draw|kill"),
        fix("Исправь: у for нужно двоеточие", "for coin in self.coins.collide(self.player)", "for coin in self.coins.collide(self.player):"),
        fix("Исправь: kill это вызов", "coin.kill", "coin.kill()"),
        build("Убери монету", "coin.kill|(|)", "draw|update"),
        build("Добавь очко", "self.score|+=|1", "-=|=="),
        type("Сбрось счёт в ноль", "self.score = 0"),
        type("Если круги игрока и бомбы пересеклись", "if self.player.hits_circle(self.bomb):")
    )),
    Lesson("Тайловая карта и камера", "TileMap строит мир из строк: # твёрдый тайл, остальные символы твои (P игрок, o монета). Camera следует за героем, а bounds не даёт выйти за карту.\n>self.tm = TileMap(LEVEL, tile=48)\n>self.coins = self.tm.take(\"o\")\n>self.px, self.py = self.tm.take(\"P\")[0]\n>self.cam = Camera(self.W, self.H, bounds=(0, 0, self.tm.width, self.tm.height))\n>self.cam.follow(self.px, self.py, dt)\n>self.cam.update(dt)\n>self.tm.draw(surf, self.cam, {\"#\": (120, 90, 60)})\ntake(\"o\") находит символ, стирает его с карты и отдаёт центры клеток в пикселях: так расставляют монеты и врагов. cam.apply(x, y) переводит мировые координаты в экранные.", listOf(
        choice("Что значит # в карте?", "Твёрдый тайл (земля, стена)", "Монета", "Игрок"),
        choice("Что делает tm.take(\"o\")?", "Находит символ, стирает его и отдаёт центры клеток", "Рисует монету", "Удаляет карту"),
        choice("Зачем Camera.follow?", "Плавно ведёт камеру за целью", "Рисует карту", "Двигает монеты"),
        choice("Как перевести мировые координаты в экранные?", "cam.apply(x, y)", "cam.follow(x, y)", "cam.update(x, y)"),
        gap("Дополни: создай карту", "tm = ___(LEVEL, tile=48)", "TileMap", "Camera|Group"),
        gap("Дополни: камера следует за героем", "cam.___(px, py, dt)", "follow", "apply|shake"),
        gap("Дополни: найди монеты и сотри их с карты", "coins = tm.___(\"o\")", "take", "draw|find2"),
        fix("Исправь: TileMap получает карту LEVEL, затем размер клетки tile", "self.tm = TileMap(tile=48)", "self.tm = TileMap(LEVEL, tile=48)"),
        fix("Исправь: камеру нужно обновлять вызовом", "self.cam.update", "self.cam.update(dt)"),
        build("Нарисуй карту с камерой", "self.tm.draw|(|surf|,|self.cam|)", "take|follow"),
        build("Веди камеру за героем", "self.cam.follow|(|self.px|,|self.py|,|dt|)", "draw|apply"),
        type("Обнови камеру", "self.cam.update(dt)"),
        type("Создай карту из LEVEL с клеткой 48", "self.tm = TileMap(LEVEL, tile=48)")
    ))
)
