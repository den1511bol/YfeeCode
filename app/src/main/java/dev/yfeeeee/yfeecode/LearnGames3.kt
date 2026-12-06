// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

fun gamesLessons3(): List<Lesson> = listOf(
    Lesson("Физика платформера", "Body это тело с гравитацией и столкновением с тайлами. Его x и y левый верхний угол. Прыжок прощает ошибки: койот-время 0,1 с и буфер нажатия 0,12 с.\n>self.body = Body(x - 15, y - 20, 30, 44, jump_speed=830)\n>self.body.vx = self.joy.value[0] * 300\n>if self.a.pressed:\n>    self.body.jump()\n>if not self.a.down:\n>    self.body.cut_jump()\n>self.body.update(self.tm, dt)\nbody.update(tm, dt) двигает тело, применяет гравитацию и ставит флаги on_ground, hit_wall, hit_ceiling, just_jumped, just_landed. cut_jump делает прыжок ниже, если кнопку отпустили раньше: так прыжок управляется силой нажатия.", listOf(
        choice("Что значат x и y у Body?", "Левый верхний угол", "Центр", "Скорость"),
        choice("Что делает body.jump()?", "Просит прыжок (с койот-временем и буфером)", "Двигает тело вправо", "Рисует тело"),
        choice("Зачем нужен cut_jump?", "Прыжок короче, если кнопку отпустили", "Прыжок выше", "Остановка игры"),
        choice("О чём говорит body.on_ground?", "Тело стоит на земле", "Тело мертво", "Тело быстрое"),
        gap("Дополни: обнови физику", "self.body.___(self.tm, dt)", "update", "jump|draw"),
        gap("Дополни: горизонтальная скорость", "self.body.___ = self.joy.value[0] * 300", "vx", "vy|jump"),
        gap("Дополни: прыжок по нажатию", "if self.a.___:\n    self.body.jump()", "pressed", "down2|vx"),
        fix("Исправь: jump это вызов", "self.body.jump", "self.body.jump()"),
        fix("Исправь: у if нужно двоеточие", "if not self.a.down", "if not self.a.down:"),
        build("Прыгни", "self.body.jump|(|)", "update|draw"),
        build("Обнови физику тела", "self.body.update|(|self.tm|,|dt|)", "jump|draw"),
        type("Сделай прыжок короче", "self.body.cut_jump()"),
        type("Если кнопка A не зажата", "if not self.a.down:")
    )),
    Lesson("Частицы и твины", "Particles выпускает много маленьких частиц, tween плавно меняет поля объекта, after и every вызывают функцию по таймеру.\n>self.parts = Particles()\n>self.tween(self.star, {\"y\": 600, \"alpha\": 120}, 1.5, \"out_bounce\")\n>self.after(0.5, lambda: self.parts.emit(270, 400, 20, color=[YELLOW, WHITE]))\n>self.parts.update(dt)\n>self.parts.draw(surf)\n>self.parts.emit(x, y, 20, speed=(40, 220), life=(0.3, 0.8), color=[YELLOW, WHITE], size=(2, 5), gravity=400)\n>self.game.shake(12, 0.3)\nПара в speed, life и size это диапазон: каждая частица берёт случайное значение. Плавности: linear, out_quad, out_back, out_bounce, out_elastic и другие. Каждые полсекунды: self.every(0.5, fn).", listOf(
        choice("Что делает Scene.tween?", "Плавно меняет поля объекта", "Рисует частицы", "Играет звук"),
        choice("Что делает self.after(0.5, fn)?", "Вызывает fn через полсекунды", "Вызывает fn каждые 0.5 кадра", "Останавливает игру"),
        choice("Что делает self.every(1.0, fn)?", "Вызывает fn каждую секунду", "Вызывает fn один раз", "Удаляет fn"),
        choice("Что делает game.shake?", "Трясёт весь экран", "Тасует спрайты", "Ускоряет игру"),
        gap("Дополни: создай эмиттер", "self.parts = ___()", "Particles", "Group|Camera"),
        gap("Дополни: выпусти частицы", "self.parts.___(x, y, 20)", "emit", "draw|update"),
        gap("Дополни: обнови частицы", "self.parts.___(dt)", "update", "emit|kill"),
        fix("Исправь: запятая между аргументами", "self.game.shake(12 0.3)", "self.game.shake(12, 0.3)"),
        fix("Исправь: draw нужен холст surf", "self.parts.draw()", "self.parts.draw(surf)"),
        build("Выпусти 20 частиц", "self.parts.emit|(|x|,|y|,|20|)", "update|draw"),
        build("Встряхни экран", "self.game.shake|(|12|,|0.3|)", "emit|tween"),
        type("Обнови частицы", "self.parts.update(dt)"),
        type("Создай эмиттер частиц", "self.parts = Particles()")
    )),
    Lesson("Звук", "sfx играет короткий звук. Если файла coin.wav или coin.ogg нет, играет встроенный 8-битный пресет: coin, jump, hit, shoot, explode, lose, win, click, bounce, eat, powerup. Без аудио игра просто молчит и не падает.\n>set_volume(0.5)\n>self.add(Label(\"Тапни: звук coin\", (270, 400), 36, WHITE))\n>toggle_mute()\n>sfx(\"coin\")\n>if y < 100:\nМузыка идёт из файла: music(\"theme.ogg\"), останавливает stop_music(). Свои файлы клади в папку assets рядом со скриптом. Громкость от 0 до 1.", listOf(
        choice("Что делает sfx(\"coin\")?", "Играет короткий звук", "Рисует монету", "Сохраняет рекорд"),
        choice("Что будет, если нет файла coin.wav?", "Сыграет встроенный пресет", "Игра упадёт", "Будет тишина всегда"),
        choice("Что делает toggle_mute()?", "Включает и выключает звук", "Удаляет звуки", "Меняет мелодию"),
        choice("Что делает music(\"theme.ogg\")?", "Играет фоновую музыку из файла", "Играет звук один раз", "Останавливает звук"),
        gap("Дополни: короткий звук прыжка", "___(\"jump\")", "sfx", "music|play"),
        gap("Дополни: громкость половина", "set_volume(___)", "0.5", "50|loud"),
        gap("Дополни: переключи mute", "___()", "toggle_mute", "stop_music|sfx"),
        fix("Исправь: имя звука это строка", "sfx(coin)", "sfx(\"coin\")"),
        fix("Исправь: не хватает скобки", "sfx(\"coin\"", "sfx(\"coin\")"),
        build("Сыграй звук прыжка", "sfx|(|\"jump\"|)", "music|stop_music"),
        build("Сделай потише", "set_volume|(|0.3|)", "sfx|music"),
        type("Останови музыку", "stop_music()"),
        type("Сыграй звук coin", "sfx(\"coin\")")
    )),
    Lesson("Интерфейс: Label, Button, Dialog", "Виджеты кладут на сцену через self.add. Label показывает текст, и если дать вместо текста функцию lambda, текст обновляется сам. Button вызывает функцию по нажатию. Зелёная кнопка принимает или покупает, красная отклоняет или отменяет.\n>self.add(Label(lambda: \"Счёт: %d\" % self.n, (270, 100), 40, WHITE))\n>self.add(ProgressBar((60, 160, 420, 30), lambda: min(self.n / 10, 1)))\n>self.add(Button(\"Плюс\", (140, 300, 260, 80), self.plus, GREEN))\n>self.add(Button(\"Сброс\", (140, 420, 260, 80), self.ask, RED))\n>self.dialog(\"Сброс\", \"Обнулить счёт?\", [(\"Да\", self.reset, GREEN), (\"Нет\", None, RED)])\nrect у Button это (x, y, ширина, высота). Dialog забирает все касания, пока не закроют. Свой текст с русскими буквами: draw_text(surf, \"Привет\", (x, y), 28, WHITE, \"center\").", listOf(
        choice("Какого цвета кнопка «принять»?", "Зелёная", "Красная", "Серая"),
        choice("Какого цвета кнопка «отмена»?", "Красная", "Зелёная", "Синяя"),
        choice("Зачем lambda в Label?", "Чтобы текст обновлялся сам", "Чтобы текст исчез", "Чтобы был красивый шрифт"),
        choice("Что делает Scene.dialog?", "Показывает окно с кнопками", "Рисует круг", "Закрывает игру"),
        gap("Дополни: кнопка", "self.add(___(\"Плюс\", (140, 300, 260, 80), self.plus, GREEN))", "Button", "Label|Panel"),
        gap("Дополни: полоса прогресса", "self.add(___((60, 160, 420, 30), 0.5))", "ProgressBar", "Label|Button"),
        gap("Дополни: надпись", "self.add(___(\"Счёт\", (270, 100), 40, WHITE))", "Label", "Button|Dialog"),
        fix("Исправь: текст со счётом должен обновляться сам", "self.add(Label(\"Счёт: %d\" % self.n, (270, 100), 40, WHITE))", "self.add(Label(lambda: \"Счёт: %d\" % self.n, (270, 100), 40, WHITE))"),
        fix("Исправь: сначала прямоугольник, потом функция", "Button(\"Плюс\", self.plus, (140, 300, 260, 80), GREEN)", "Button(\"Плюс\", (140, 300, 260, 80), self.plus, GREEN)"),
        build("Кнопка отмены в диалоге", "(\"Нет\"|,|None|,|RED|)", "GREEN|self.reset"),
        build("Подпись со счётом", "Label|(|lambda: \"Счёт: %d\" % self.n|,|(270, 100)|,|40|,|WHITE|)", "Button|self.plus"),
        type("Добавь зелёную кнопку Плюс", "self.add(Button(\"Плюс\", (140, 300, 260, 80), self.plus, GREEN))"),
        type("Обнули счёт n", "self.n = 0")
    ))
)
