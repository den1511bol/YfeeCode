#!/usr/bin/env python3
# YfeeCode pygame — developer: @yfeeeee
"""Проверка Python-слоя для игр (pgame + games/*) на десктопе без Android: SDL_VIDEODRIVER=dummy, SDL_AUDIODRIVER=dummy.

  pip install pygame-ce==2.5.8
  python3 tools/pygame/gamedev_check.py [--shots DIR]

Шаги (каждый в отдельном процессе): 1) компиляция файлов; 2) unit-тесты pgame (геометрия экрана, касания и мультитач, сцены, пауза,
таймеры, твины, коллизии, TileMap и Body, камера, частицы, UI, сохранения, ресурсы-заглушки, текст без шрифта, BaseException из цикла
не глотается); 3) каждая игра из games/ играется «ботом» через настоящие события касаний на экранах 480x800 и 1080x2400: без
исключений, кадр не пустой, игра продвинулась (счёт/путь), скриншоты сохраняются в --shots; 4) те же игры с PG_NO_MEDIA=1 (нет
шрифта, картинок, звука); 5) контекст проекта в pg_runner (cwd, import своих модулей, assets/, сброс кэша при горячем перезапуске)."""
import argparse
import json
import os
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
ASSETS = os.path.join(ROOT, "pygame", "src", "main", "assets", "pygame")
GAMES = ["snake", "flappy", "platformer", "shooter", "breakout"]
SIZES = ["480x800", "1080x2400"]


def child_env(**extra):
    env = dict(os.environ, SDL_VIDEODRIVER="dummy", SDL_AUDIODRIVER="dummy", PYTHONDONTWRITEBYTECODE="1")
    env.update(extra)
    return env


# =====================================================================================================================
# unit-тесты (процесс --unit)
# =====================================================================================================================
FAILS = []


def check(cond, msg):
    if not cond:
        FAILS.append(msg)
        print("  FAIL: " + msg)
    return cond


def near(a, b, eps=0.5):
    return abs(a - b) <= eps


def unit():
    sys.path.insert(0, ASSETS)
    import pygame
    import pgkit
    import pgame as pg
    from pgame import Scene, Game

    tmp = tempfile.mkdtemp(prefix="pgame_unit_")
    os.environ["PG_PROJECT_DIR"] = tmp

    class Rec(Scene):
        """Сцена, которая записывает всё, что с ней делают."""

        def __init__(self):
            self.ev, self.updates, self.btn_pressed = [], 0, 0
            self.log = []

        def on_enter(self):
            self.log.append("enter")

        def on_exit(self):
            self.log.append("exit")

        def on_touch(self, kind, t):
            self.ev.append((kind, round(t.x), round(t.y), t.id))

        def on_tap(self, x, y):
            self.ev.append(("tap", round(x), round(y)))

        def on_swipe(self, d, t):
            self.ev.append(("swipe", d))

        def update(self, dt):
            self.updates += 1

    def frames(g, n, hook=None):
        return g.run(frames=n, hook=hook, fixed_dt=1 / 60)

    # --- геометрия: letterbox и expand --------------------------------------------------------------------------------
    print("[unit] геометрия")
    g = Game("t", size=(540, 960), mode="letterbox", window=(480, 800))
    check(near(g.scale, 800 / 960, 1e-3) and g.W == 540 and g.H == 960, "letterbox: масштаб и виртуальный размер")
    check(g.ox > 0 and g.oy == 0, "letterbox: поля по бокам, %s" % ((g.ox, g.oy),))
    x, y = g.to_virtual(*g.to_screen(123, 456))
    check(near(x, 123, 1e-6) and near(y, 456, 1e-6), "to_virtual(to_screen(p)) == p")
    g2 = Game("t", size=(540, 960), mode="expand", window=(1080, 2400))
    check(g2.W == 540 and g2.H == 1200 and near(g2.scale, 2.0, 1e-6) and (g2.ox, g2.oy) == (0, 0), "expand 1080x2400: 540x1200, x2, без полей")
    g3 = Game("t", size=(540, 960), mode="expand", window=(480, 800))
    check(g3.W == 540 and 880 <= g3.H <= 910, "expand 480x800: H=%s" % g3.H)
    g4 = Game("t", size=(540, 960), mode="expand", window=(1000, 300))   # очень широкий экран: высота ограничена снизу
    check(g4.H == 720, "expand: нижняя граница высоты, H=%s" % g4.H)
    g = Game("t", size=(540, 960), mode="expand", window=(480, 800))
    pygame.display.set_mode((800, 480))     # окно поменяло размер (PiP, поворот): геометрия пересчитывается сама
    g._layout()
    check(g.dw == 800 and g.H == 720, "пересчёт после смены размера окна: %s" % ((g.dw, g.H),))
    pygame.display.set_mode((480, 800))
    g._layout()
    try:
        Game("t", window=(480, 800)).run()
        check(False, "run() без сцены должен падать с ValueError")
    except ValueError:
        pass

    # --- касания, жесты, мультитач ------------------------------------------------------------------------------------
    print("[unit] касания")
    g = Game("t", size=(540, 960), mode="letterbox", window=(480, 800))
    sc = g.push(Rec())

    def h_tap(g, n):
        if n == 0:
            g.fake_touch("down", 100, 200)
            g.fake_touch("up", 100, 200)
            g.fake_touch("down", 100, 400, 2)
            g.fake_touch("move", 300, 405, 2)
            g.fake_touch("up", 300, 405, 2)
            g.fake_touch("down", 400, 600, 3)
            g.fake_touch("move", 400, 400, 3)
            g.fake_touch("up", 400, 400, 3)
            g.fake_touch("down", 10, 10, 4)       # два пальца одновременно
            g.fake_touch("down", 500, 900, 5)
    frames(g, 2, h_tap)
    kinds = [e[0] for e in sc.ev]
    check(("tap", 100, 200) in sc.ev, "tap в виртуальных координатах: %s" % sc.ev[:3])
    check(("swipe", "right") in sc.ev and ("swipe", "up") in sc.ev, "swipe right/up: %s" % [e for e in sc.ev if e[0] == "swipe"])
    check(kinds.count("down") >= 5 and "move" in kinds and "up" in kinds, "down/move/up доходят до сцены")
    check(g.touch_count == 2 and g.pointer is not None, "мультитач: два активных касания, %d" % g.touch_count)
    g.fake_touch("up", 10, 10, 4)
    g.fake_touch("up", 500, 900, 5)
    frames(g, 1)
    check(g.touch_count == 0, "после up касаний нет")
    pygame.event.post(pygame.event.Event(pygame.MOUSEBUTTONDOWN, pos=g.to_screen(50, 60), button=1))
    pygame.event.post(pygame.event.Event(pygame.MOUSEBUTTONUP, pos=g.to_screen(50, 60), button=1))
    pygame.event.post(pygame.event.Event(pygame.MOUSEBUTTONDOWN, pos=g.to_screen(7, 7), button=1, touch=True))   # дубль касания: игнор
    sc.ev.clear()
    frames(g, 1)
    check(("tap", 50, 60) in sc.ev and len([e for e in sc.ev if e[0] == "down"]) == 1, "мышь работает, дубль touch=True игнорируется: %s" % sc.ev)

    # --- виджеты управления: джойстик + кнопка одновременно ----------------------------------------------------------------
    print("[unit] джойстик, кнопки, мультитач")
    g = Game("t", size=(540, 960), mode="letterbox", window=(480, 800))
    sc = g.push(Rec())
    joy = sc.add(pg.Joystick(radius=70))
    btn = sc.add(pg.TouchButton("A", (440, 850), 50, key=pygame.K_SPACE))
    dpad = sc.add(pg.DPad((100, 500), 150))
    seen = {"p": 0, "r": 0}
    orig_update = sc.update

    def upd(dt):
        seen["p"] += btn.pressed
        seen["r"] += btn.released
        orig_update(dt)
    sc.update = upd

    def h_joy(g, n):
        if n == 1:
            g.fake_touch("down", 100, 700, 1)       # джойстик (левая нижняя зона)
            g.fake_touch("down", 440, 850, 2)       # кнопка A одновременно
            g.fake_touch("down", 100, 500, 3)       # крестовина
        if n == 3:
            g.fake_touch("move", 190, 700, 1)
            g.fake_touch("move", 160, 500, 3)
    frames(g, 6, h_joy)
    check(joy.active and joy.value[0] > 0.9 and abs(joy.value[1]) < 0.1, "джойстик вправо: %s" % (joy.value,))
    check(btn.down and seen["p"] == 1, "кнопка A зажата, pressed ровно один кадр (%d)" % seen["p"])
    check(dpad.value == (1, 0) and dpad.right and not dpad.left, "крестовина вправо: %s" % (dpad.value,))
    check(not any(e[0] == "down" and e[3] in (1, 2, 3) for e in sc.ev), "касания виджетов не попадают в on_touch сцены")
    g.fake_touch("up", 190, 700, 1)
    g.fake_touch("up", 440, 850, 2)
    g.fake_touch("up", 160, 500, 3)
    frames(g, 2)
    check(not joy.active and joy.value == (0.0, 0.0) and not btn.down and seen["r"] == 1 and dpad.value == (0, 0), "после отпускания всё в нуле")
    pygame.event.post(pygame.event.Event(pygame.KEYDOWN, key=pygame.K_SPACE, mod=0, unicode=" ", scancode=44))
    pygame.event.post(pygame.event.Event(pygame.KEYDOWN, key=pygame.K_RIGHT, mod=0, unicode="", scancode=79))
    frames(g, 2)
    check(btn.down and joy.value[0] == 1.0 and dpad.value == (1, 0), "клавиатура: пробел = A, стрелка вправо = джойстик")
    pygame.event.post(pygame.event.Event(pygame.KEYUP, key=pygame.K_SPACE, mod=0))
    pygame.event.post(pygame.event.Event(pygame.KEYUP, key=pygame.K_RIGHT, mod=0))
    frames(g, 1)
    check(not btn.down and joy.value == (0.0, 0.0), "клавиши отпущены")

    # --- кнопка, диалог, подписи -------------------------------------------------------------------------------------------
    print("[unit] UI")
    g = Game("t", size=(540, 960), mode="letterbox", window=(480, 800))
    sc = g.push(Rec())
    clicks = []
    sc.add(pg.Button("Ок", (20, 20, 200, 80), lambda: clicks.append(1)))
    sc.add(pg.Label(lambda: "Счёт %d" % len(clicks), (270, 480)))
    sc.add(pg.ProgressBar((20, 140, 300, 24), lambda: 1.7, text="полоса"))
    sc.add(pg.Panel((20, 200, 300, 100), title="Панель"))
    frames(g, 1)

    def tap(g, x, y, i=1):
        g.fake_touch("down", x, y, i)
        g.fake_touch("up", x, y, i)
    tap(g, 100, 60)
    frames(g, 2)
    check(clicks == [1], "Button: tap внутри = один on_click")
    tap(g, 400, 400)
    g.fake_touch("down", 100, 60, 7)
    g.fake_touch("up", 400, 400, 7)
    frames(g, 2)
    check(clicks == [1], "Button: палец ушёл с кнопки = нет клика")
    done = []
    dlg = sc.dialog("Заголовок", "Длинный текст диалога, который переносится на несколько строк, потому что он очень длинный.",
                    [("Да", lambda: done.append("да"), pg.GREEN), ("Нет", None, pg.RED)])
    frames(g, 2)
    tap(g, 100, 60, 8)      # кнопка под модальным окном не должна нажаться
    frames(g, 1)
    check(clicks == [1], "модальный Dialog блокирует виджеты под ним")
    tap(g, *dlg.buttons[0].rect.center, 9)
    frames(g, 2)
    check(done == ["да"] and dlg not in sc.ui, "Dialog: кнопка вызывает callback и закрывает окно")
    check(sc.ev and not any(e[0] == "tap" and e[1:] == (100, 60) for e in sc.ev), "касания виджетов не стали tap-ами сцены")

    # --- стек сцен, back, пауза, BaseException -----------------------------------------------------------------------------
    print("[unit] сцены, пауза, цикл")
    g = Game("t", size=(540, 960), window=(480, 800))
    a, b = Rec(), Rec()
    g.push(a)
    g.push(b)
    check(a.log == ["enter"] and b.log == ["enter"] and g.scene is b, "push вызывает on_enter")
    c = Rec()
    g.replace(c)
    check(b.log == ["enter", "exit"] and g.scene is c and len(g.stack) == 2, "replace: on_exit старой")
    pygame.event.post(pygame.event.Event(pygame.KEYDOWN, key=pygame.K_ESCAPE, mod=0))
    frames(g, 1)
    check(g.scene is a and c.log[-1] == "exit", "Escape закрывает верхнюю сцену")
    a.on_back = lambda: True
    pygame.event.post(pygame.event.Event(pygame.KEYDOWN, key=pygame.K_ESCAPE, mod=0))
    frames(g, 1)
    check(g.scene is a, "on_back() == True: сцена остаётся")
    del a.on_back
    pygame.event.post(pygame.event.Event(pygame.KEYDOWN, key=pygame.K_ESCAPE, mod=0))
    n = g.run(frames=50, fixed_dt=1 / 60)
    check(not g.stack and n < 50, "Escape на последней сцене завершает run()")
    g = Game("t", window=(480, 800))
    a = g.push(Rec())
    pygame.event.post(pygame.event.Event(pygame.QUIT))
    check(g.run(frames=50, fixed_dt=1 / 60) < 50, "QUIT завершает цикл")

    g = Game("t", window=(480, 800))
    a = g.push(Rec())
    frames(g, 3)
    u0 = a.updates
    pygame.event.post(pygame.event.Event(pygame.WINDOWFOCUSLOST))
    frames(g, 5)
    check(g.paused and a.updates == u0, "потеря фокуса = пауза, update стоит (%d -> %d)" % (u0, a.updates))
    pygame.event.post(pygame.event.Event(pygame.WINDOWFOCUSGAINED))
    frames(g, 3)
    check(not g.paused and a.updates > u0, "возврат фокуса снимает паузу")

    flips, gets = [0], [0]
    of, og = pygame.display.flip, pygame.event.get

    def cf(*a, **k):
        flips[0] += 1
        return of(*a, **k)

    def cg(*a, **k):
        gets[0] += 1
        return og(*a, **k)
    pygame.display.flip, pygame.event.get = cf, cg
    try:
        g = Game("t", window=(480, 800))
        g.push(Rec())
        frames(g, 7)
        check(flips[0] == 7 and gets[0] == 7, "цикл вызывает display.flip и event.get каждый кадр (%d/%d)" % (flips[0], gets[0]))

        class Restart(BaseException):
            pass

        def boom(*a, **k):
            raise Restart()
        pygame.event.get = boom
        try:
            frames(g, 3)
            check(False, "BaseException из event.get должен вылететь из run()")
        except Restart:
            pass
        pygame.event.get = cg
        pygame.display.flip = boom
        try:
            frames(g, 3)
            check(False, "BaseException из display.flip должен вылететь из run()")
        except Restart:
            pass
    finally:
        pygame.display.flip, pygame.event.get = of, og
    g = Game("t", window=(480, 800))
    g.push(Rec())
    frames(g, 10)
    check(near(g.time, 10 / 60, 1e-6), "fixed_dt: игровое время %.4f" % g.time)

    # --- таймеры, твины, easing --------------------------------------------------------------------------------------------
    print("[unit] таймеры, твины")
    ts, hits = pg.Timers(), []
    ts.after(0.5, lambda: hits.append("a"))
    ts.every(0.2, lambda: hits.append("e"), times=3)
    ev2 = ts.every(0.1, lambda: hits.append("x"))
    for _ in range(30):
        ts.update(0.05)
        if len(hits) > 0 and ev2 and hits.count("x") >= 5:
            ev2.cancel()
    check(hits.count("a") == 1 and hits.count("e") == 3, "Timers: after один раз, every(times=3) три раза: %s" % hits)
    check(5 <= hits.count("x") <= 6, "Timer.cancel останавливает повтор (%d)" % hits.count("x"))
    ts2, cnt = pg.Timers(), []
    ts2.every(0.001, lambda: cnt.append(1))
    ts2.update(100.0)
    check(len(cnt) <= 60, "every при огромном dt не вызывается тысячи раз (%d)" % len(cnt))

    class O:
        x, a = 0.0, 1.0
    o, d, fin = O(), {"v": 10.0}, []
    tws = pg.Tweens()
    tws.add(o, {"x": 100, "a": 0}, 1.0, "linear", on_done=lambda: fin.append(1))
    tws.add(d, {"v": 20.0}, 0.5, "out_quad", delay=0.5)
    tws.update(0.5)
    check(near(o.x, 50, 1e-6) and near(o.a, 0.5, 1e-6) and d["v"] == 10.0, "Tween: середина пути и delay")
    tws.update(0.5)
    check(o.x == 100 and o.a == 0 and fin == [1] and near(d["v"], 15.0 + 0, 6), "Tween: конец, on_done")
    tws.update(1.0)
    check(d["v"] == 20.0 and not tws.items, "Tween: dict-цель дошла и список очищен")
    for name in pg.EASE:
        check(near(pg.ease(name, 0), 0, 1e-9) and near(pg.ease(name, 1), 1, 1e-9), "ease %s: 0->0, 1->1" % name)
    check(pg.ease("нет-такой", 0.3) == 0.3, "неизвестный easing = linear")

    # --- коллизии ------------------------------------------------------------------------------------------------------
    print("[unit] коллизии")
    check(pg.rects_overlap((0, 0, 10, 10), pygame.Rect(9, 9, 5, 5)) and not pg.rects_overlap((0, 0, 10, 10), (10, 0, 5, 5)), "AABB")
    check(pg.circles_overlap(0, 0, 5, 9, 0, 5) and not pg.circles_overlap(0, 0, 5, 11, 0, 5), "круги")
    check(pg.circle_rect_overlap(12, 5, 3, (0, 0, 10, 10)) and not pg.circle_rect_overlap(14, 5, 3, (0, 0, 10, 10)), "круг-прямоугольник")
    check(pg.point_in_rect(5, 5, (0, 0, 10, 10)) and not pg.point_in_rect(10, 5, (0, 0, 10, 10)), "точка в прямоугольнике")

    # --- TileMap и Body -------------------------------------------------------------------------------------------------
    print("[unit] TileMap, физика")
    tm = pg.TileMap(["          ", "   o      ", "##########"], 10)
    check(tm.find("o") == [(3, 1)] and tm.take("o") == [(35.0, 15.0)] and tm.get(3, 1) == " ", "find/take стирают символ и дают центры")
    check(tm.collides(pygame.FRect(0, 20, 10, 10)) and tm.is_solid_at(5, 25) and not tm.is_solid_at(5, 5), "collides/is_solid_at")
    check(tm.collides(pygame.FRect(-5, 0, 3, 10)) and not pg.TileMap(["#"], 10, walls=False).collides(pygame.FRect(-5, 0, 3, 5)), "стены за краем карты (walls)")
    body = pg.Body(20, 0, 8, 8)
    for _ in range(60):
        body.update(tm, 1 / 60)
    check(body.on_ground and near(body.y + body.h, 20, 0.01) and body.vy == 0, "Body падает и встаёт на землю: %.2f" % (body.y + body.h))
    body.jump()
    check(body.update(tm, 1 / 60) and body.just_jumped and body.vy < 0, "jump() на земле")
    airtime = 1
    while not body.on_ground and airtime < 300:
        body.update(tm, 1 / 60)
        airtime += 1
    check(body.on_ground and body.just_landed and 30 < airtime < 80, "прыжок заканчивается приземлением (%d кадров)" % airtime)
    body.y = 5.0
    body.vy = 0
    body.update(tm, 1 / 60)
    body.jump()                                  # буфер прыжка: нажали в воздухе чуть раньше приземления
    jumped = False
    for _ in range(30):
        jumped |= body.update(tm, 1 / 60)
    check(jumped, "буфер прыжка срабатывает при приземлении")
    tm2 = pg.TileMap(["            ", "     _  #   ", "############"], 10)
    b2 = pg.Body(10, 4, 6, 8)
    b2.vx = 50.0
    walls = 0
    for _ in range(150):
        b2.vx = 50.0
        b2.update(tm2, 1 / 60)
        walls += b2.hit_wall == 1
    check(near(b2.x + b2.w, 80, 0.2) and walls > 0 and b2.on_ground, "ступенька (_) взята, стена (#) останавливает: x+w=%.2f" % (b2.x + b2.w))
    b3 = pg.Body(10, 12, 6, 8)
    b3.vx = 3000.0
    b3.update(tm2, 0.05)
    check(b3.x + b3.w <= 80.01, "быстрое тело не пролетает сквозь стену: %.1f" % (b3.x + b3.w))
    tm3 = pg.TileMap(["##########", "          ", "##########"], 10)
    b4 = pg.Body(20, 10, 6, 8)
    b4.jump()
    hit = False
    for _ in range(20):
        b4.update(tm3, 1 / 60)
        hit |= b4.hit_ceiling
    check(hit and b4.y >= 10 - 0.01, "удар головой о потолок")
    tm4 = pg.TileMap(["          ", "          ", "####  ####"], 10)
    b5 = pg.Body(44, 0, 6, 6)
    for _ in range(120):
        b5.update(tm4, 1 / 60)
    check(b5.y > 40, "тело проваливается в яму")

    # --- спрайты, анимация, группы, частицы, камера ------------------------------------------------------------------------
    print("[unit] спрайты, камера, частицы")
    s1 = pg.Sprite(x=50, y=50, size=(20, 10))
    check(s1.rect.center == (50, 50) and s1.rect.size == (20, 10), "Sprite.rect по центру")
    s1.vx = 10
    s1.update(1.0)
    check(near(s1.x, 60, 1e-6), "Sprite.update двигает")
    surf = pygame.Surface((200, 100))
    s1.angle, s1.alpha, s1.scale, s1.flip_x = 30, 100, 1.5, True
    s1.draw(surf)
    grp = pg.Group(pg.Sprite(x=0, y=0, size=(10, 10)), pg.Sprite(x=5, y=5, size=(10, 10)), pg.Sprite(x=100, y=100, size=(10, 10)))
    first = grp.items[0]
    check(len(grp.collide(first)) == 1, "Group.collide")
    grp.items[1].kill()
    grp.update(0.1)
    check(len(grp) == 2, "Group.update убирает убитых")
    other = pg.Group(pg.Sprite(x=2, y=2, size=(10, 10)))
    check(len(grp.collide_group(other)) == 1, "Group.collide_group")
    sheet = pygame.Surface((40, 10))
    an = pg.Animation.from_sheet(sheet, 10, 10, fps=10)
    an.update(0.25)
    check(len(an.frames) == 4 and an.index == 2, "Animation.from_sheet: 4 кадра, индекс 2")
    an.update(0.2)
    check(an.index == 0, "Animation зациклена")
    an2 = pg.Animation(an.frames, fps=10, loop=False)
    an2.update(5)
    check(an2.done and an2.index == 3, "Animation без цикла останавливается на последнем кадре")
    sp = pg.Sprite(x=0, y=0, size=(10, 10))
    sp.add_anim("run", pg.Animation(an.frames, 10))
    sp.update(0.15)
    check(sp.image is an.frames[1], "Sprite играет анимацию")
    check(pg.pixel_art(["xx.", ".x."], {"x": (255, 0, 0)}, 3).get_size() == (9, 6), "pixel_art размер")

    pt = pg.Particles(max_count=50)
    pt.emit(0, 0, 100, life=(0.2, 0.3))
    check(len(pt) == 50, "Particles: предел max_count")
    pt.draw(surf)
    for _ in range(30):
        pt.update(0.05)
    check(len(pt) == 0, "Particles: частицы гаснут")

    cam = pg.Camera(100, 100, bounds=(0, 0, 300, 300))
    cam.follow(1000, 1000)
    check((cam.x, cam.y) == (200, 200), "Camera.follow упирается в bounds")
    cam.follow(-50, -50)
    check((cam.x, cam.y) == (0, 0), "Camera: левый верхний край")
    cam.bounds = (0, 0, 60, 60)
    cam.follow(10, 10)
    check((cam.x, cam.y) == (-20, -20), "Camera: карта меньше экрана — по центру")
    cam.bounds = None
    cam.look_at(500, 500)
    cam.shake(10, 0.2)
    cam.update(0.05)
    check(cam.ox != 0 or cam.oy != 0, "Camera.shake смещает")
    sx, sy = cam.apply(500, 500)
    wx, wy = cam.to_world(sx, sy)
    check(near(wx, 500, 1e-6) and near(wy, 500, 1e-6), "Camera.apply / to_world обратимы")
    cam.update(1.0)
    check(cam.ox == 0 and cam.oy == 0, "тряска затухает")

    # --- сохранения -----------------------------------------------------------------------------------------------------
    print("[unit] сохранения")
    check(pg.load_data() == {}, "нет файла = пустой словарь")
    check(pg.data_set("a", 1) and os.path.isfile(os.path.join(tmp, ".save.json")), "data_set пишет .save.json в папке проекта")
    pg._saves.clear()
    check(pg.data_get("a") == 1, "данные читаются из файла")
    with open(os.path.join(tmp, ".save.json"), "w") as f:
        f.write("{битый json")
    pg._saves.clear()
    check(pg.load_data() == {} and pg.data_get("x", 5) == 5, "битый JSON не роняет игру")
    check(pg.record("hs", 10) and not pg.record("hs", 5) and pg.record("hs", 20) and pg.data_get("hs") == 20, "record: выше лучше")
    check(pg.record("t", 5.0, higher=False) and not pg.record("t", 6.0, higher=False) and pg.record("t", 4.0, higher=False), "record: ниже лучше")
    check(not pg.record("z", 0), "первый нулевой результат не рекорд")
    os.environ["PG_PROJECT_DIR"] = "/nonexistent/dir/x"
    check(pg.save_data({"a": 1}) is False, "запись в недоступную папку возвращает False, без исключения")
    os.environ["PG_PROJECT_DIR"] = tmp
    pg._saves.clear()

    # --- ресурсы и звук -------------------------------------------------------------------------------------------------
    print("[unit] ресурсы")
    im = pg.load_image("нет_такого.png", (20, 30))
    check(im.get_size() == (20, 30) and pg.load_image("нет_такого.png", (20, 30)) is im, "нет картинки = заглушка нужного размера (из кэша)")
    os.makedirs(os.path.join(tmp, "assets"))
    pygame.image.save(pygame.Surface((7, 9)), os.path.join(tmp, "assets", "hero.png"))
    if pgkit.image_ok():
        check(pg.load_image("hero.png").get_size() == (7, 9), "картинка находится в assets/ проекта")
        check(pg.load_image("hero.png", (14, 18)).get_size() == (14, 18), "load_image(size) масштабирует")
    check(pg.asset_path("hero.png") and pg.asset_path("нет.png") is None, "asset_path")
    check(pg.load_sound("нет.wav") is None, "нет звука = None")
    for nm in ("coin", "jump", "нет-такого", "hit"):
        pg.sfx(nm)
    pg.music("нет.ogg")
    pg.set_volume(0.5)
    check(pg.toggle_mute() is True and pg.is_muted(), "mute")
    pg.sfx("coin")
    pg.set_mute(False)
    wav = pg.synth_wav(440, 880, 50, "noise")
    check(wav[:4] == b"RIFF" and len(wav) > 100, "synth_wav даёт WAV")
    if pgkit.audio_ok():
        check(pg.load_sound("coin") is not None, "пресет coin создаёт Sound")

    # --- текст -----------------------------------------------------------------------------------------------------------
    print("[unit] текст")
    check(pg.render_text("Привет, мир!", 28).get_width() > 20, "русский текст рисуется")
    r = pg.draw_text(surf, "Много слов в одной строке, которая не помещается", (0, 0), 20, maxw=120)
    check(r.h > 40 and len(pg.wrap_text("a b c d e f g h", 20, 30)) > 1, "перенос по maxw")
    check(pg.translit("Привет Ёжик") == "Privet Ezhik", "translit")
    os.environ["PG_NO_MEDIA"] = "1"
    t = pg.render_text("Запасной шрифт!", 24)
    check(t.get_width() > 20 and pgkit.get_font(20) is None, "без pygame.font: битмап-шрифт с транслитом")
    pg.draw_text(surf, "Привет", (5, 5), 24, anchor="center")
    check(pg.load_image("hero.png", (3, 3)).get_size() == (3, 3) and pg.load_sound("win") is None, "без media: картинка-заглушка, звук None")
    del os.environ["PG_NO_MEDIA"]

    # --- Scene без super().__init__, shake, screenshot --------------------------------------------------------------------
    g = Game("t", window=(480, 800))

    class Mini(Scene):          # не вызывает super().__init__ и не определяет ничего лишнего
        def on_enter(self):
            self.after(0.1, lambda: setattr(self, "ok", True))
            self.tween(self, {"v": 5}, 0.1, "linear")
            self.v = 0.0
    m = g.push(Mini())
    g.shake(10, 0.2)
    frames(g, 12)
    check(getattr(m, "ok", False) and near(m.v, 5, 1e-6), "Scene.after/tween работают без super().__init__()")
    shot = os.path.join(tmp, "s.png")
    check(g.screenshot(shot) and os.path.getsize(shot) > 100, "screenshot")

    print("[unit] %s" % ("FAILED: %d" % len(FAILS) if FAILS else "ok"))
    return 0 if not FAILS else 1


# =====================================================================================================================
# игры (процесс --game NAME SIZE)
# =====================================================================================================================
def make_bot(name, g, rt):
    """Бот, который играет через настоящие события касаний; rt — словарь с результатами."""
    def tap(x, y, i=1):
        g.fake_touch("down", x, y, i)
        g.fake_touch("up", x, y, i)

    def swipe(x, y, dx, dy, i=1):
        g.fake_touch("down", x, y, i)
        g.fake_touch("move", x + dx / 2, y + dy / 2, i)
        g.fake_touch("up", x + dx, y + dy, i)

    def snake(g, n):
        s = g.scene
        if n == 5:
            swipe(270, 600, 0, -150)                          # настоящий свайп вверх
        ax, ay = s.apple if s.apple else s.body[0]
        hx, hy = s.body[0]
        want = ("right" if ax > hx else "left") if (ax != hx and s.dir[1] != 0) else (("down" if ay > hy else "up") if ay != hy and s.dir[0] != 0 else None)
        if want and n % 2 == 0 and n > 8 and not s.queue:
            swipe(270, 600, {"right": 150, "left": -150}.get(want, 0), {"down": 150, "up": -150}.get(want, 0))
        rt["score"] = max(rt.get("score", 0), s.score)
        rt["alive"] = not s.dead
        dlg = [w for w in s.ui if w.modal]
        if s.dead and dlg and n % 10 == 0:                      # проиграли: жмём «Заново» в диалоге (проверка модального окна на экране)
            tap(*dlg[0].buttons[0].rect.center, 5)
            rt["restarts"] = rt.get("restarts", 0) + 1

    def flappy(g, n):
        s = g.scene
        b = s.bird
        if n == 3:
            tap(270, 500)
        ahead = [p for p in s.pipes if p[0] + 96 > b.x - 20]
        target = (ahead[0][1] + 25) if ahead else g.H * 0.45
        if s.state == "play" and b.y > target and b.vy > -100:
            tap(270, 500)
        rt["score"] = s.score
        rt["alive"] = s.state != "dead"

    def platformer(g, n):
        s = g.scene
        if n == 3:
            g.fake_touch("down", 120, g.H - 300, 1)           # джойстик
            g.fake_touch("move", 230, g.H - 300, 1)           # вправо
        if n > 3 and n % 40 == 0:
            g.fake_touch("down", g.W - 92, g.H - 110, 2)      # кнопка A (прыжок), мультитач вместе с джойстиком
        if n > 3 and n % 40 == 18:
            g.fake_touch("up", g.W - 92, g.H - 110, 2)
        rt["x"] = s.body.x
        rt["coins"] = s.coins
        rt["over"] = s.over
        rt["lives"] = s.lives

    def shooter(g, n):
        s = g.scene
        if n == 2:
            g.fake_touch("down", s.ship.x, s.ship.y + 100, 1)
        tx = min(((e.x, e.y) for e in s.enemies if e.y < s.ship.y), key=lambda p: -p[1], default=(g.W / 2, 0))[0]
        g.fake_touch("move", tx, s.ship.y + 130, 1)
        rt["score"] = s.score
        rt["lives"] = s.lives

    def breakout(g, n):
        s = g.scene
        if n == 3:
            tap(270, 300)
        g.fake_touch("move" if g.touches else "down", s.ball[0], 800, 1)
        rt["score"] = s.score
        rt["lives"] = s.lives

    return {"snake": snake, "flappy": flappy, "platformer": platformer, "shooter": shooter, "breakout": breakout}[name]


def game_child(name, size, frames, shots):
    sys.path.insert(0, ASSETS)
    sys.path.insert(0, os.path.join(ASSETS, "games"))
    os.environ["PG_WINDOW"] = size
    os.environ["PG_PROJECT_DIR"] = tempfile.mkdtemp(prefix="pgame_game_")
    import importlib
    import pygame
    import random
    random.seed(20260101)                                    # игры случайны: фиксируем, чтобы проверка была воспроизводимой
    mod = importlib.import_module(name)
    g = mod.make()
    rt = {}
    bot = make_bot(name, g, rt)
    shots_at = {frames // 3, frames - 1}
    out = {"name": name, "size": size, "shots": []}
    t0 = time.time()

    def hook(g, n):
        bot(g, n)
        if shots and n in shots_at:
            p = os.path.join(shots, "%s_%s_%d.png" % (name, size, n))
            pygame.image.save(pygame.display.get_surface(), p)
            out["shots"].append(p)
    done = g.run(frames=frames, hook=hook, fixed_dt=1 / 60)
    scr = pygame.display.get_surface()
    w, h = scr.get_size()
    colors = len({tuple(scr.get_at((x * w // 60, y * h // 60)))[:3] for x in range(60) for y in range(60)})
    out.update(frames=done, colors=colors, ms=round((time.time() - t0) * 1000 / max(1, done), 2), rt=rt, W=g.W, H=g.H, screen=[w, h])
    print("RESULT " + json.dumps(out))
    return 0


# критерии «игра продвинулась»: (имя, функция по rt)
PROGRESS = {
    "snake": lambda rt: rt.get("score", 0) >= 3,
    "flappy": lambda rt: rt.get("score", 0) >= 2,
    "platformer": lambda rt: rt.get("x", 0) > 700 and rt.get("coins", 0) >= 1,
    "shooter": lambda rt: rt.get("score", 0) >= 30,
    "breakout": lambda rt: rt.get("score", 0) >= 30,
}
FRAMES = {"snake": 1500, "flappy": 1500, "platformer": 1800, "shooter": 1200, "breakout": 1500}


def run_games(shots, no_media=False):
    ok = True
    for name in GAMES:
        for size in (SIZES[:1] if no_media else SIZES):
            env = child_env(PG_NO_MEDIA="1") if no_media else child_env()
            fr = 400 if no_media else FRAMES[name]
            cmd = [sys.executable, "-I", os.path.abspath(__file__), "--game", name, size, str(fr)] + (["--shots", shots] if shots and not no_media else [])
            try:
                p = subprocess.run(cmd, env=env, capture_output=True, text=True, timeout=300)
            except subprocess.TimeoutExpired:
                print("  FAIL %s %s: таймаут" % (name, size))
                ok = False
                continue
            line = [ln for ln in p.stdout.splitlines() if ln.startswith("RESULT ")]
            if p.returncode != 0 or not line:
                print("  FAIL %s %s: код %s\n%s" % (name, size, p.returncode, (p.stdout + p.stderr)[-1500:]))
                ok = False
                continue
            r = json.loads(line[0][7:])
            good = r["colors"] >= 6 and (no_media or PROGRESS[name](r["rt"]))
            print("  %s %-10s %-9s кадров %d, цветов %d, %.1f мс/кадр, виртуальный %dx%d, bot=%s" % (
                "ok  " if good else "FAIL", name, size, r["frames"], r["colors"], r["ms"], r["W"], r["H"], r["rt"]))
            ok &= good
    return ok


# =====================================================================================================================
# контекст проекта в pg_runner
# =====================================================================================================================
SCRIPT = '''import os, sys
import pygame
import pgame
import mylib
here = os.path.dirname(os.path.abspath(__file__))
with open(os.path.join("assets", "data.txt"), encoding="utf-8") as f:   # относительный путь: cwd = папка скрипта
    data = f.read().strip()
print("[ctx] lib=%s data=%s cwd=%s path0=%s proj=%s" % (mylib.VALUE, data, os.getcwd() == here, sys.path[0] == here, pgame.project_dir() == here), flush=True)


class S(pgame.Scene):
    def draw(self, s):
        s.fill((20, 40, 60))


pgame.Game("ctx", window=(240, 400)).run(S())
'''


def check_project_context():
    sys.path.insert(0, ASSETS)
    tmp = tempfile.mkdtemp(prefix="pgproj_")
    os.makedirs(os.path.join(tmp, "assets"))
    with open(os.path.join(tmp, "assets", "data.txt"), "w", encoding="utf-8") as f:
        f.write("hello")
    with open(os.path.join(tmp, "mylib.py"), "w") as f:
        f.write("VALUE = 1\n")
    script = os.path.join(tmp, "main.py")
    with open(script, "w") as f:
        f.write(SCRIPT)
    log, flag = os.path.join(tmp, "run.log"), os.path.join(tmp, "restart.json")
    code = "import sys; sys.path.insert(0, %r); import pg_runner; sys.exit(0 if pg_runner.run(%r, %r, %r) else 1)" % (ASSETS, script, log, flag)
    p = subprocess.Popen([sys.executable, "-c", code], env=child_env(PG_PROJECT_DIR=""), cwd="/", stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    ok = True

    def wait(cond, sec=15.0):
        t0 = time.time()
        while time.time() - t0 < sec:
            if cond():
                return True
            time.sleep(0.1)
        return False

    def text():
        try:
            with open(log, encoding="utf-8") as f:
                return f.read()
        except OSError:
            return ""
    try:
        if not wait(lambda: "[ctx]" in text()):
            print("  FAIL: скрипт не запустился\n" + text()[-1200:])
            return False
        first = [ln for ln in text().splitlines() if ln.startswith("[ctx]")][0]
        good = "lib=1 data=hello cwd=True path0=True proj=True" in first
        print("  %s контекст проекта: %s" % ("ok  " if good else "FAIL", first))
        ok &= good
        with open(os.path.join(tmp, "mylib.py"), "w") as f:
            f.write("VALUE = 2\n")
        with open(flag + ".tmp", "w") as f:
            json.dump({"script": script, "token": "t1"}, f)
        os.replace(flag + ".tmp", flag)
        got = wait(lambda: "lib=2" in text())
        ack = os.path.join(tmp, "restart.ack.json")
        print("  %s горячий перезапуск: свой модуль и pgame перечитаны (lib=2), ack=%s" % ("ok  " if got else "FAIL", os.path.isfile(ack)))
        ok &= got
    finally:
        p.kill()
        p.wait()
    return ok


# =====================================================================================================================
def check_compile():
    import py_compile
    files = [os.path.join(ASSETS, f) for f in ("pgame.py", "pg_runner.py", "pgkit.py")]
    files += [os.path.join(ASSETS, "games", f + ".py") for f in GAMES] + [os.path.abspath(__file__)]
    ok = True
    for f in files:
        try:
            py_compile.compile(f, doraise=True, cfile=os.path.join(tempfile.gettempdir(), "pgc_%d.pyc" % abs(hash(f))))
        except py_compile.PyCompileError as e:
            print("  FAIL compile: %s" % e)
            ok = False
    print("  %s компиляция %d файлов" % ("ok  " if ok else "FAIL", len(files)))
    return ok


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--unit", action="store_true", help=argparse.SUPPRESS)
    ap.add_argument("--game", nargs=3, metavar=("NAME", "SIZE", "FRAMES"), help=argparse.SUPPRESS)
    ap.add_argument("--shots", help="папка для скриншотов игр")
    ap.add_argument("--quick", action="store_true", help="без прогона игр с PG_NO_MEDIA и без проверки pg_runner")
    a = ap.parse_args()
    if a.unit:
        return unit()
    if a.game:
        return game_child(a.game[0], a.game[1], int(a.game[2]), a.shots)
    try:
        import pygame  # noqa: F401
    except ImportError:
        print("pygame-ce не установлен: pip install pygame-ce==2.5.8")
        return 2
    if a.shots:
        os.makedirs(a.shots, exist_ok=True)
    results = []
    print("[1] компиляция")
    results.append(check_compile())
    print("[2] unit-тесты pgame")
    p = subprocess.run([sys.executable, "-I", os.path.abspath(__file__), "--unit"], env=child_env(), capture_output=True, text=True, timeout=300)
    tail = [ln for ln in p.stdout.splitlines() if "FAIL" in ln or ln.startswith("[unit] ok")]
    print("\n".join("  " + ln for ln in tail) if tail else "  " + (p.stdout + p.stderr)[-1500:])
    results.append(p.returncode == 0)
    if p.returncode != 0:
        print((p.stderr or "")[-1500:])
    print("[3] игры играет бот (касания, 480x800 и 1080x2400)")
    results.append(run_games(a.shots))
    if not a.quick:
        print("[4] игры без шрифта, картинок и звука (PG_NO_MEDIA=1)")
        results.append(run_games(None, no_media=True))
        print("[5] pg_runner: контекст проекта и горячий перезапуск")
        results.append(check_project_context())
    print("GAMEDEV RESULT:", "ALL OK" if all(results) else "FAILED")
    return 0 if all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
