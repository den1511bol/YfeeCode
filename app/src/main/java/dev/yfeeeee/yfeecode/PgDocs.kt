// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

/**
 * Подсказки для Pygame и движка pgame (assets/pygame/pgame.py, список: docs/pygame/pgame_api.txt): имена с однострочным описанием
 * для автодополнения (Completer) и правила для Hints. Работает только для файлов, где есть import pygame или import pgame.
 */
object PgDocs {
    private val importRe = Regex("""(?m)^[ \t]*(?:from|import)[ \t]+(?:pygame|pgame)\b""")
    private val pgameRe = Regex("""(?m)^[ \t]*(?:from|import)[ \t]+pgame\b""")

    fun used(text: String): Boolean = text.length < 400_000 && importRe.containsMatchIn(text)
    fun usesPgame(text: String): Boolean = text.length < 400_000 && pgameRe.containsMatchIn(text)

    private val aliasRe = Regex("""(?m)^[ \t]*import[ \t]+(pygame|pgame)[ \t]+as[ \t]+(\w+)""")

    /** Реальное имя модуля для объекта слева от точки с учётом «import pygame as pg». */
    private fun realName(obj: String, text: String): String =
        aliasRe.findAll(text).firstOrNull { it.groupValues[2] == obj }?.groupValues?.get(1) ?: obj

    /** Подсказки членов для obj. owner: слово перед obj (в «pygame.time.» owner = pygame), пустая строка если его нет.
     *  pgame-члены (self, game, pgame) только в файлах с импортом pgame; time без pygame. перед ним не трогаем. */
    fun lookup(obj: String, owner: String, text: String): List<Pair<String, String>>? {
        if (!used(text)) return null
        val key = realName(obj, text)
        if ((key == "game" || key == "self" || key == "pgame") && !usesPgame(text)) return null
        if (key == "time" && realName(owner, text) != "pygame") return null
        return members[key]
    }

    private fun d(vararg s: String): List<Pair<String, String>> = s.map { it.substringBefore('|') to it.substringAfter('|') }

    /** Имена pgame для «from pgame import ...» и для слов в файле. */
    val names: List<Pair<String, String>> = d(
        "Game|окно и цикл игры", "Scene|сцена: логика и рисование", "Sprite|спрайт: картинка или цветная фигура", "Group|группа спрайтов",
        "Animation|анимация из кадров", "Camera|камера мира", "Particles|частицы", "TileMap|карта из ASCII-строк", "Body|физика платформера",
        "Joystick|плавающий джойстик", "TouchButton|круглая кнопка A/B", "DPad|крестовина", "Label|текст на экране", "Button|кнопка",
        "ProgressBar|полоса прогресса", "Panel|плашка-подложка", "Tweens|менеджер твинов", "Timers|менеджер таймеров",
        "pixel_art|Surface из строк-пикселей и палитры", "shape_surface|цветная фигура rect/circle/tri/diamond", "load_image|картинка с кэшем",
        "load_sound|звук из файла или пресета", "sfx|короткий звук", "music|фоновая музыка", "stop_music|остановить музыку", "set_volume|громкость",
        "toggle_mute|включить/выключить звук", "asset_path|найти файл ресурса", "project_dir|папка проекта", "load_data|прочитать .save.json",
        "save_data|записать .save.json", "data_get|прочитать значение сохранения", "data_set|записать значение сохранения",
        "record|сохранить рекорд", "ease|функция плавности", "draw_text|текст с переносом и русским", "render_text|Surface с текстом",
        "text_size|размер текста", "wrap_text|перенос строк", "rects_overlap|пересечение прямоугольников", "circles_overlap|пересечение кругов",
        "circle_rect_overlap|круг и прямоугольник", "point_in_rect|точка в прямоугольнике", "clamp|ограничить число", "lerp|плавный переход a к b",
        "sign|знак числа", "dist|расстояние между точками", "angle_to|угол от точки к точке", "shade|светлее/темнее цвет", "mix|смешать цвета",
        "WHITE|цвет", "BLACK|цвет", "GRAY|цвет", "DARK|цвет", "GREEN|цвет (принять)", "RED|цвет (отмена)", "BLUE|цвет", "YELLOW|цвет",
        "ORANGE|цвет", "PURPLE|цвет", "CYAN|цвет", "PINK|цвет"
    )

    private val gameMembers = d(
        "run|главный цикл: run(scene)", "push|положить сцену на стек", "pop|убрать верхнюю сцену", "replace|заменить сцену", "quit|остановить цикл",
        "pause|пауза", "resume|продолжить", "shake|тряска экрана", "axis|(x, y) из стрелок и WASD", "key_down|клавиша зажата", "touches|активные касания",
        "touch_count|число касаний", "pointer|последняя точка касания", "to_virtual|пиксели окна в координаты игры", "to_screen|координаты игры в пиксели",
        "screenshot|сохранить кадр в png", "W|ширина экрана игры", "H|высота экрана игры", "surface|поверхность рисования", "time|игровое время"
    )
    private val sceneMembers = d(
        "on_enter|сцену положили на стек", "on_exit|сцену убрали", "update|логика кадра, dt в секундах", "draw|рисование на surf", "on_touch|касание: kind, t",
        "on_tap|короткое касание x, y", "on_swipe|свайп left/right/up/down", "on_key|клавиатура: key, down", "on_back|обработать Back самому",
        "on_pause|игра на паузе", "on_resume|игра продолжилась", "add|добавить виджет", "remove|убрать виджет", "dialog|модальное окно", "after|вызвать через sec секунд",
        "every|вызывать каждые sec секунд", "tween|плавно менять поля объекта", "bg|цвет фона сцены", "ui|список виджетов"
    )

    /** Члены по имени объекта слева от точки: pygame., pygame.draw., game., self. и так далее. */
    val members: Map<String, List<Pair<String, String>>> = mapOf(
        "pygame" to d("init|запустить pygame", "quit|завершить pygame", "display|окно и экран", "draw|рисование фигур", "Rect|прямоугольник", "Surface|поверхность (картинка)",
            "event|события", "key|клавиатура", "time|время и Clock", "font|шрифты", "mixer|звук", "transform|масштаб и поворот", "image|загрузка картинок",
            "mouse|мышь и касания", "Color|цвет", "math|Vector2 и математика", "sprite|спрайты pygame", "QUIT|событие закрытия окна",
            "KEYDOWN|нажатие клавиши", "KEYUP|отпускание клавиши", "MOUSEBUTTONDOWN|нажатие мыши/касание", "MOUSEMOTION|движение мыши/пальца"),
        "draw" to d("rect|прямоугольник", "circle|круг", "line|линия", "lines|ломаная", "polygon|многоугольник", "ellipse|эллипс", "arc|дуга", "aaline|гладкая линия"),
        "display" to d("set_mode|создать окно: set_mode((w, h))", "flip|показать кадр (обязательно в цикле)", "update|обновить экран", "set_caption|заголовок окна", "get_surface|экран"),
        "event" to d("get|все события кадра (без него приложение зависнет)", "poll|одно событие без ожидания", "wait|ждать событие", "post|отправить событие", "Event|создать событие", "clear|очистить очередь"),
        "key" to d("get_pressed|какие клавиши зажаты", "get_mods|Shift/Ctrl/Alt", "set_repeat|автоповтор клавиш"),
        "time" to d("Clock|часы кадров: Clock().tick(60)", "get_ticks|миллисекунды с запуска", "wait|пауза в мс", "delay|пауза в мс (лучше считать dt)"),
        "font" to d("Font|шрифт из файла или None", "SysFont|системный шрифт", "init|запустить шрифты"),
        "mixer" to d("init|запустить звук", "Sound|короткий звук", "music|фоновая музыка", "Channel|канал звука", "quit|выключить звук"),
        "transform" to d("scale|изменить размер", "smoothscale|плавное изменение размера", "rotate|повернуть", "rotozoom|повернуть и масштабировать", "flip|отразить"),
        "image" to d("load|загрузить картинку", "save|сохранить картинку"),
        "mouse" to d("get_pos|позиция мыши/касания", "get_pressed|нажатые кнопки", "set_visible|показать/скрыть курсор"),
        "clock" to d("tick|ждать кадр: tick(60) вернёт мс", "get_fps|текущий FPS", "get_time|мс между кадрами"),
        "screen" to d("fill|залить цветом", "blit|нарисовать Surface", "get_rect|прямоугольник экрана", "get_width|ширина", "get_height|высота"),
        "surf" to d("fill|залить цветом", "blit|нарисовать Surface", "get_rect|прямоугольник", "get_width|ширина", "get_height|высота"),
        "rect" to d("colliderect|пересекается с Rect", "collidepoint|точка внутри", "move|сдвинутая копия", "inflate|изменить размер", "clip|пересечение", "center|центр",
            "x|левый край", "y|верх", "w|ширина", "h|высота", "left|левый край", "right|правый край", "top|верх", "bottom|низ"),
        "pgame" to names,
        "game" to gameMembers,
        "self" to sceneMembers
    )
}
