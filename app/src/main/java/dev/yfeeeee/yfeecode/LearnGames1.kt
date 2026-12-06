// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

fun gamesLessons1(): List<Lesson> = listOf(
    Lesson("Первое окно и цикл", "Игра это цикл: каждый кадр читаем события, рисуем и показываем картинку.\n>pygame.init()\n>screen = pygame.display.set_mode((480, 800))\n>clock = pygame.time.Clock()\n>for event in pygame.event.get():\n>    if event.type == pygame.QUIT:\n>        running = False\n>screen.fill((20, 24, 40))\n>pygame.display.flip()\n>clock.tick(60)\nclock.tick(60) держит около 60 кадров в секунду. Без pygame.event.get() окно зависнет. flip() показывает всё, что нарисовано в кадре.", listOf(
        choice("Что делает pygame.display.flip()?", "Показывает нарисованный кадр", "Закрывает окно", "Читает касания", explain = "Нарисовать мало: кадр нужно показать через flip()."),
        choice("Зачем нужен clock.tick(60)?", "Держит около 60 кадров в секунду", "Рисует 60 кругов", "Закрывает игру через 60 секунд"),
        choice("Что будет, если не вызывать pygame.event.get()?", "Окно зависнет", "Игра ускорится", "Ничего"),
        gap("Дополни: запусти pygame", "pygame.___()", "init", "start|run"),
        gap("Дополни: создай окно 480 на 800", "screen = pygame.display.___((480, 800))", "set_mode", "init|flip"),
        fix("Исправь: забыты скобки у вызова", "pygame.init", "pygame.init()"),
        fix("Исправь: после if нужно двоеточие", "if event.type == pygame.QUIT", "if event.type == pygame.QUIT:"),
        build("Закрась экран тёмным цветом", "screen.fill|(|(20, 24, 40)|)", "flip|draw"),
        build("Покажи кадр", "pygame.display.flip|(|)", "pygame.quit|fill"),
        type("Создай часы: переменная clock", "clock = pygame.time.Clock()"),
        type("Останови цикл: running равно False", "running = False")
    )),
    Lesson("Рисование", "Координаты: (0, 0) в левом верхнем углу, x растёт вправо, y вниз. Цвет это тройка (красный, зелёный, синий) от 0 до 255.\n>pygame.draw.rect(screen, (90, 200, 120), (60, 100, 200, 120))\n>pygame.draw.circle(screen, (255, 200, 60), (240, 400), 50)\n>pygame.draw.line(screen, (255, 255, 255), (0, 600), (480, 700), 4)\n>font = pygame.font.Font(None, 48)\n>label = font.render(\"Score 10\", True, (255, 255, 255))\n>screen.blit(label, (20, 20))\nrect берёт (x, y, ширина, высота), circle берёт центр и радиус. Рисуй после fill и до flip. Русский текст удобнее выводить через draw_text из pgame (урок 14).", listOf(
        choice("Где находится точка (0, 0)?", "В левом верхнем углу", "В центре", "В левом нижнем углу"),
        choice("Какой цвет (255, 0, 0)?", "Красный", "Зелёный", "Синий"),
        choice("Что делает screen.blit(label, (20, 20))?", "Выводит картинку или текст в точку (20, 20)", "Удаляет текст", "Закрашивает экран"),
        choice("Что задаёт rect (60, 100, 200, 120)?", "x, y, ширину и высоту", "Два угла", "Центр и радиус"),
        gap("Дополни: нарисуй круг", "pygame.draw.___(screen, (255, 200, 60), (240, 400), 50)", "circle", "rect|line"),
        gap("Дополни: нарисуй прямоугольник", "pygame.draw.___(screen, (90, 200, 120), (60, 100, 200, 120))", "rect", "circle|blit"),
        fix("Исправь: центр круга это пара в скобках", "pygame.draw.circle(screen, (255, 0, 0), 240, 400, 50)", "pygame.draw.circle(screen, (255, 0, 0), (240, 400), 50)"),
        fix("Исправь: размеры прямоугольника тоже в скобках", "pygame.draw.rect(screen, (0, 255, 0), 60, 100, 200, 120)", "pygame.draw.rect(screen, (0, 255, 0), (60, 100, 200, 120))"),
        build("Нарисуй круг радиусом 50", "pygame.draw.circle|(|screen|,|(255, 200, 60)|,|(240, 400)|,|50|)", "rect|line"),
        build("Выведи подпись в левый верх", "screen.blit|(|label|,|(20, 20)|)", "fill|flip"),
        type("Создай шрифт размера 48", "font = pygame.font.Font(None, 48)"),
        type("Нарисуй картинку текста Score 10 белым", "label = font.render(\"Score 10\", True, (255, 255, 255))")
    )),
    Lesson("Движение и dt", "Путь равен скорости, умноженной на время. dt это время с прошлого кадра в секундах, и тогда скорость не зависит от FPS.\n>dt = clock.tick(60) / 1000\n>speed = 200\n>x += speed * dt\n>if x > 480:\n>    x = 0\n>pygame.draw.circle(screen, (255, 200, 60), (int(x), 400), 30)\ntick возвращает миллисекунды, поэтому делим на 1000. Скорость 200 пикселей в секунду: за кадр на 60 FPS это около 3 пикселей. Для рисования координаты приводим к int.", listOf(
        choice("Что такое dt?", "Время с прошлого кадра в секундах", "Номер кадра", "Размер окна"),
        choice("Зачем умножать скорость на dt?", "Чтобы скорость не зависела от FPS", "Чтобы игра шла быстрее", "Чтобы окно не закрывалось"),
        choice("Скорость 200 пикселей в секунду, dt = 0.5. На сколько сдвинется x?", "На 100", "На 200", "На 400"),
        choice("Что возвращает clock.tick(60)?", "Миллисекунды с прошлого кадра", "Число кадров", "Секунды работы игры"),
        gap("Дополни: миллисекунды в секунды", "dt = clock.tick(60) / ___", "1000", "60|100"),
        gap("Дополни: прибавь путь к x", "x ___ speed * dt", "+=", "=|=="),
        fix("Исправь: правильно писать +=", "x =+ speed * dt", "x += speed * dt"),
        fix("Исправь: после if нужно двоеточие", "if x > 480", "if x > 480:"),
        build("Сдвинь x с учётом dt", "x|+=|speed|*|dt", "-=|/"),
        build("Если x ушёл за правый край", "if|x|>|480|:", "=|while"),
        type("Верни x в начало", "x = 0"),
        type("Посчитай dt в секундах", "dt = clock.tick(60) / 1000")
    )),
    Lesson("Касания", "На телефоне касание пальцем приходит в pygame как нажатие мыши, поэтому для одного пальца хватает событий мыши.\n>elif event.type == pygame.MOUSEBUTTONDOWN:\n>    px, py = event.pos\n>if pygame.mouse.get_pressed()[0]:\n>    px, py = pygame.mouse.get_pos()\nMOUSEBUTTONDOWN срабатывает один раз в момент касания, а get_pressed()[0] верно, пока палец на экране. Несколько пальцев и свайпы удобнее в pgame (урок 5). В окошке PiP касания не приходят: оно только для просмотра.", listOf(
        choice("Как pygame видит касание пальцем?", "Как нажатие мыши", "Как нажатие клавиши", "Никак"),
        choice("Что лежит в event.pos?", "Координаты (x, y) касания", "Номер пальца", "Время касания"),
        choice("Что вернёт pygame.mouse.get_pressed()[0]?", "True, пока палец на экране", "Позицию касания", "Число пальцев"),
        choice("Когда срабатывает MOUSEBUTTONDOWN?", "Один раз, в момент касания", "Каждый кадр", "Когда палец отпустили"),
        gap("Дополни событие касания", "elif event.type == pygame.___:", "MOUSEBUTTONDOWN", "KEYDOWN|QUIT"),
        gap("Дополни: позиция пальца сейчас", "px, py = pygame.mouse.___()", "get_pos", "get_pressed|pos"),
        fix("Исправь: pos это поле, а не функция", "px, py = event.pos()", "px, py = event.pos"),
        fix("Исправь: get_pressed нужно вызвать", "if pygame.mouse.get_pressed[0]:", "if pygame.mouse.get_pressed()[0]:"),
        build("Запомни точку касания", "px, py|=|event.pos", "event.type|get_pos"),
        build("Если палец на экране", "if|pygame.mouse.get_pressed()|[0]|:", "get_pos|=="),
        type("Возьми позицию пальца сейчас", "px, py = pygame.mouse.get_pos()"),
        type("Проверь событие нажатия мыши (elif)", "elif event.type == pygame.MOUSEBUTTONDOWN:")
    )),
    Lesson("Game и Scene из pgame", "pgame это мини-движок: он сам крутит цикл (events, update, draw, flip) и сам масштабирует виртуальный экран под телефон. Ты пишешь только сцену.\n>from pgame import Game, Scene, YELLOW\n>class Play(Scene):\n>    bg = (20, 24, 40)\n>    def on_enter(self):\n>        self.x, self.y = self.W / 2, self.H / 2\n>    def update(self, dt):\n>        self.y += 100 * dt\n>    def on_tap(self, x, y):\n>        self.x, self.y = x, y\n>    def draw(self, surf):\n>        pygame.draw.circle(surf, YELLOW, (int(self.x), int(self.y)), 30)\n>Game(\"Первая сцена\", size=(540, 960), mode=\"expand\").run(Play())\nself.W и self.H размер виртуального экрана, касания приходят уже в его координатах. Все пальцы сразу: game.touches, самый старый: game.pointer.", listOf(
        choice("Что делает Game.run?", "Запускает цикл: события, update, draw, flip", "Рисует один круг", "Создаёт спрайт"),
        choice("Где в Scene рисовать?", "В draw(surf)", "В on_enter", "В on_tap"),
        choice("Что такое dt в update(dt)?", "Секунды с прошлого кадра", "Номер кадра", "Скорость игрока"),
        choice("Что получает on_tap?", "Координаты касания x и y", "Номер кадра", "Размер экрана"),
        gap("Дополни: сцена наследует Scene", "class Play(___):", "Scene", "Game|Sprite"),
        gap("Дополни: логика кадра", "def ___(self, dt):", "update", "draw|on_tap"),
        gap("Дополни: обработчик касания", "def on_tap(self, ___, ___):", "x|y", "dt|surf"),
        fix("Исправь: у метода нужен self", "def update(dt):", "def update(self, dt):"),
        fix("Исправь: у class нужно двоеточие", "class Play(Scene)", "class Play(Scene):"),
        build("Запусти игру", "Game(\"Моя игра\", size=(540, 960))|.|run|(|Play()|)", "pygame.init|Scene"),
        type("Опусти круг вниз на 100 пикселей в секунду", "self.y += 100 * dt"),
        type("Поставь круг в центр экрана", "self.x, self.y = self.W / 2, self.H / 2")
    ))
)
