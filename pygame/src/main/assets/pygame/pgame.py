# YfeeCode pygame — developer: @yfeeeee
"""pgame: мини-движок для игр на pygame (чистый Python, без numpy, только pygame.font/image/mixer, которые есть в сборке).

Главное:
  Game(size=(540, 960), mode="expand")   окно, виртуальное разрешение с масштабом на любой экран, цикл с dt
  Scene                                  сцена: on_enter/update/draw/on_touch/on_tap/on_swipe/on_key/on_back/on_exit
  Sprite, Group, Animation               спрайты, анимации (из кадров и спрайтшита)
  TileMap, Body                          карта из ASCII-строк и физика платформера
  Camera, Particles, Tweens, Timers      камера (слежение, тряска), частицы, твины, таймеры after()/every()
  Joystick, TouchButton, DPad            сенсорное управление (мультитач)
  Label, Button, ProgressBar, Panel, Dialog   интерфейс
  load_image/load_sound/sfx/music        ресурсы с кэшем и заглушками (нет файла = цветная фигура/тишина)
  load_data/save_data/data_get/data_set/record   сохранения в .save.json в папке проекта

Игра за 30 строк:
    from pgame import Game, Scene, Label
    class Play(Scene):
        def on_enter(self):
            self.x = 100
            self.add(Label("Привет!", (270, 100), size=40))
        def update(self, dt):
            self.x += 120 * dt
        def draw(self, s):
            pygame.draw.circle(s, (255, 200, 60), (int(self.x) % 540, 400), 30)
        def on_tap(self, x, y):
            self.x = x
    Game(size=(540, 960)).run(Play())

Все координаты (касания, спрайты, виджеты) — в виртуальных пикселях Game.W x Game.H. Запуск: python игра.py (мышь, стрелки/WASD,
пробел, Esc) или на телефоне через pg_runner (касания, Back). Цикл вызывает pygame.event.get и display.flip каждый кадр и не
глотает BaseException, поэтому горячий перезапуск (PgRestart) работает.
"""
import io
import json
import math
import os
import random
import struct
import wave

import pygame

import pgkit

# ---------------------------------------------------------------------------------------------------------------------
# цвета и математика

WHITE = (255, 255, 255)
BLACK = (0, 0, 0)
GRAY = (130, 135, 150)
DARK = (24, 26, 40)
GREEN = (70, 200, 110)   # принять / купить / играть
RED = (225, 70, 70)      # отклонить / отмена / выход
BLUE = (70, 130, 230)
YELLOW = (255, 210, 70)
ORANGE = (255, 150, 60)
PURPLE = (160, 100, 230)
CYAN = (80, 220, 230)
PINK = (255, 110, 170)

TAU = math.tau


def clamp(v, lo, hi):
    return lo if v < lo else hi if v > hi else v


def lerp(a, b, t):
    return a + (b - a) * t


def sign(v):
    return (v > 0) - (v < 0)


def dist(x1, y1, x2, y2):
    return math.hypot(x2 - x1, y2 - y1)


def angle_to(x1, y1, x2, y2):
    """Угол (градусы, 0 = вправо, по часовой на экране) от точки 1 к точке 2."""
    return math.degrees(math.atan2(y2 - y1, x2 - x1))


def shade(color, k):
    """Светлее (k>1) или темнее (k<1)."""
    return tuple(int(clamp(c * k, 0, 255)) for c in color[:3])


def mix(c1, c2, t):
    return tuple(int(lerp(a, b, t)) for a, b in zip(c1[:3], c2[:3]))


# ---------------------------------------------------------------------------------------------------------------------
# коллизии

def _r(a):
    return a if isinstance(a, (pygame.Rect, pygame.FRect)) else pygame.FRect(*a)


def rects_overlap(a, b):
    """AABB: a и b — pygame.Rect или кортеж (x, y, w, h)."""
    return _r(a).colliderect(_r(b))


def circles_overlap(x1, y1, r1, x2, y2, r2):
    return (x2 - x1) ** 2 + (y2 - y1) ** 2 <= (r1 + r2) ** 2


def circle_rect_overlap(cx, cy, r, rect):
    rc = _r(rect)
    nx = clamp(cx, rc.left, rc.right)
    ny = clamp(cy, rc.top, rc.bottom)
    return (cx - nx) ** 2 + (cy - ny) ** 2 <= r * r


def point_in_rect(px, py, rect):
    rc = _r(rect)
    return rc.left <= px < rc.right and rc.top <= py < rc.bottom


# ---------------------------------------------------------------------------------------------------------------------
# твины, easing, таймеры

def _out_bounce(t):
    if t < 1 / 2.75:
        return 7.5625 * t * t
    if t < 2 / 2.75:
        t -= 1.5 / 2.75
        return 7.5625 * t * t + 0.75
    if t < 2.5 / 2.75:
        t -= 2.25 / 2.75
        return 7.5625 * t * t + 0.9375
    t -= 2.625 / 2.75
    return 7.5625 * t * t + 0.984375


def _out_elastic(t):
    if t in (0, 1):
        return t
    return 2 ** (-10 * t) * math.sin((t * 10 - 0.75) * (TAU / 3)) + 1


EASE = {
    "linear": lambda t: t,
    "in_quad": lambda t: t * t,
    "out_quad": lambda t: 1 - (1 - t) * (1 - t),
    "in_out_quad": lambda t: 2 * t * t if t < 0.5 else 1 - (-2 * t + 2) ** 2 / 2,
    "in_cubic": lambda t: t ** 3,
    "out_cubic": lambda t: 1 - (1 - t) ** 3,
    "in_out_cubic": lambda t: 4 * t ** 3 if t < 0.5 else 1 - (-2 * t + 2) ** 3 / 2,
    "in_sine": lambda t: 1 - math.cos(t * math.pi / 2),
    "out_sine": lambda t: math.sin(t * math.pi / 2),
    "in_out_sine": lambda t: -(math.cos(math.pi * t) - 1) / 2,
    "in_back": lambda t: 2.70158 * t ** 3 - 1.70158 * t * t,
    "out_back": lambda t: 1 + 2.70158 * (t - 1) ** 3 + 1.70158 * (t - 1) ** 2,
    "out_bounce": _out_bounce,
    "in_bounce": lambda t: 1 - _out_bounce(1 - t),
    "out_elastic": _out_elastic,
}


def ease(name, t):
    """Значение функции плавности name (см. EASE) для t от 0 до 1; неизвестное имя = linear."""
    return EASE.get(name, EASE["linear"])(clamp(t, 0.0, 1.0))


class Tween:
    """Плавно меняет числовые поля объекта (или ключи dict): Tween(obj, {"x": 100, "alpha": 0}, 0.5)."""

    def __init__(self, target, to, dur=0.5, easing="out_quad", delay=0.0, on_done=None):
        self.target, self.to, self.dur = target, dict(to), max(1e-6, float(dur))
        self.easing, self.on_done = easing, on_done
        self.t = -float(delay)
        self.start = None
        self.done = False

    def _get(self, k):
        return self.target[k] if isinstance(self.target, dict) else getattr(self.target, k)

    def _set(self, k, v):
        if isinstance(self.target, dict):
            self.target[k] = v
        else:
            setattr(self.target, k, v)

    def update(self, dt):
        if self.done:
            return
        self.t += dt
        if self.t < 0:
            return
        if self.start is None:
            self.start = {k: self._get(k) for k in self.to}
        p = min(1.0, self.t / self.dur)
        e = ease(self.easing, p)
        for k, v in self.to.items():
            self._set(k, self.start[k] + (v - self.start[k]) * e)
        if p >= 1.0:
            self.done = True
            if self.on_done:
                self.on_done()

    def cancel(self):
        self.done = True


class Tweens:
    """Менеджер твинов (у каждой Scene есть свой: self.tweens)."""

    def __init__(self):
        self.items = []

    def add(self, target, to, dur=0.5, easing="out_quad", delay=0.0, on_done=None):
        tw = Tween(target, to, dur, easing, delay, on_done)
        self.items.append(tw)
        return tw

    def update(self, dt):
        for tw in list(self.items):
            tw.update(dt)
        self.items = [t for t in self.items if not t.done]

    def clear(self):
        self.items = []


class Timer:
    def __init__(self, delay, fn, interval=None, times=None):
        self.left, self.fn, self.interval, self.times = float(delay), fn, interval, times
        self.done = False

    def cancel(self):
        self.done = True


class Timers:
    """after(сек, fn) — один раз, every(сек, fn, times=None) — повторять. Работают по игровому времени (на паузе стоят)."""

    def __init__(self):
        self.items = []

    def after(self, delay, fn):
        t = Timer(delay, fn)
        self.items.append(t)
        return t

    def every(self, interval, fn, times=None, first=None):
        t = Timer(interval if first is None else first, fn, interval, times)
        self.items.append(t)
        return t

    def update(self, dt):
        for t in list(self.items):
            if t.done:
                continue
            t.left -= dt
            guard = 0
            while t.left <= 0 and not t.done and guard < 50:  # долгий кадр не должен вызывать every() тысячи раз
                guard += 1
                t.fn()
                if t.interval is None:
                    t.done = True
                else:
                    t.left += max(1e-3, t.interval)
                    if t.times is not None:
                        t.times -= 1
                        if t.times <= 0:
                            t.done = True
        self.items = [t for t in self.items if not t.done]

    def clear(self):
        self.items = []


# ---------------------------------------------------------------------------------------------------------------------
# ресурсы: картинки, звук, сохранения

def project_dir():
    """Папка проекта: pg_runner кладёт её в PG_PROJECT_DIR (папка запускаемого скрипта); иначе текущая папка."""
    return os.environ.get("PG_PROJECT_DIR") or os.getcwd()


def asset_path(name):
    """Ищет файл: как есть, рядом со скриптом, в assets/, assets/images, assets/sounds, в media рядом с pgame. None = нет."""
    if not name:
        return None
    if os.path.isabs(name):
        return name if os.path.isfile(name) else None
    base = project_dir()
    here = os.path.dirname(os.path.abspath(__file__))
    for d in (base, os.path.join(base, "assets"), os.path.join(base, "assets", "images"),
              os.path.join(base, "assets", "sounds"), os.path.join(here, "media")):
        p = os.path.join(d, name)
        if os.path.isfile(p):
            return p
    return None


def shape_surface(size, color=WHITE, shape="rect"):
    """Цветная фигура вместо картинки: shape = rect (со скруглением) | circle | tri | diamond."""
    w, h = int(size[0]), int(size[1])
    s = pygame.Surface((max(1, w), max(1, h)), pygame.SRCALPHA)
    if shape == "circle":
        pygame.draw.ellipse(s, color, s.get_rect())
    elif shape == "tri":
        pygame.draw.polygon(s, color, [(w // 2, 0), (w - 1, h - 1), (0, h - 1)])
    elif shape == "diamond":
        pygame.draw.polygon(s, color, [(w // 2, 0), (w - 1, h // 2), (w // 2, h - 1), (0, h // 2)])
    else:
        pygame.draw.rect(s, color, s.get_rect(), border_radius=max(2, min(w, h) // 6))
    return s


def pixel_art(rows, palette, scale=4):
    """«Пиксель-арт» из строк: каждая буква — цвет из palette, точка и пробел — прозрачно. Возвращает Surface.
        pixel_art(["..xx..", ".xxxx."], {"x": (255, 0, 0)}, 6)"""
    h = len(rows)
    w = max(len(r) for r in rows) if rows else 1
    s = pygame.Surface((max(1, w * scale), max(1, h * scale)), pygame.SRCALPHA)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            c = palette.get(ch)
            if c:
                s.fill(c, (x * scale, y * scale, scale, scale))
    return s


_images = {}


def _placeholder(name, size):
    h = sum(ord(c) for c in str(name)) % 360
    c = pygame.Color(0)
    c.hsva = (h, 55, 95, 100)
    s = shape_surface(size or (32, 32), (c.r, c.g, c.b), "rect")
    pygame.draw.rect(s, WHITE, s.get_rect(), 2, border_radius=4)
    w, hh = s.get_size()
    pygame.draw.line(s, WHITE, (3, 3), (w - 4, hh - 4), 2)
    pygame.draw.line(s, WHITE, (w - 4, 3), (3, hh - 4), 2)
    return s


def load_image(name, size=None, color=None):
    """Картинка из файла (кэш). Нет файла / нет pygame.image / ошибка = цветная заглушка нужного размера, игра не падает.
    size=(w, h) — масштабировать; color — цвет заглушки."""
    key = (name, tuple(size) if size else None, color)
    if key in _images:
        return _images[key]
    surf = None
    p = asset_path(name)
    if p and pgkit.image_ok():
        try:
            surf = pygame.image.load(p)
            surf = surf.convert_alpha() if pygame.display.get_surface() else surf
            if size:
                surf = pygame.transform.smoothscale(surf, (int(size[0]), int(size[1])))
        except Exception as e:
            print("[pgame] не удалось загрузить %s: %s" % (name, e))
            surf = None
    if surf is None:
        surf = shape_surface(size or (32, 32), color, "rect") if color else _placeholder(name, size)
    _images[key] = surf
    return surf


_audio = {"volume": 1.0, "music": 0.6, "mute": False}
_sounds = {}
PRESETS = {  # (частота от, до, мс, форма): простые «8-бит» звуки без файлов
    "coin": (880, 1320, 130, "square"), "jump": (300, 620, 150, "square"), "hit": (220, 70, 170, "noise"),
    "shoot": (900, 300, 90, "square"), "explode": (200, 40, 380, "noise"), "lose": (400, 90, 520, "square"),
    "win": (500, 1000, 320, "square"), "click": (600, 600, 45, "sine"), "bounce": (250, 380, 80, "sine"),
    "eat": (500, 900, 100, "sine"), "powerup": (400, 1200, 260, "square"),
}


def synth_wav(f0, f1=None, ms=150, form="square", volume=0.35, rate=22050):
    """Байты WAV (моно 16 бит) с «писком»: частота плавно от f0 до f1; form = square | sine | noise."""
    n = max(1, int(rate * ms / 1000))
    f1 = f0 if f1 is None else f1
    rnd = random.Random(7)
    out = bytearray()
    phase = 0.0
    att = max(1, int(rate * 0.004))
    for i in range(n):
        k = i / n
        phase += (f0 + (f1 - f0) * k) / rate
        if form == "noise":
            s = rnd.uniform(-1, 1)
        elif form == "sine":
            s = math.sin(TAU * phase)
        else:
            s = 1.0 if (phase % 1.0) < 0.5 else -1.0
        env = min(1.0, i / att) * (1 - k) ** 0.8
        out += struct.pack("<h", int(32767 * volume * env * s))
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(bytes(out))
    return buf.getvalue()


def load_sound(name):
    """pygame.mixer.Sound из файла или из PRESETS по имени («coin», «jump»...). None = звука нет (тишина)."""
    if name in _sounds:
        return _sounds[name]
    snd = None
    if pgkit.audio_ok():
        try:
            p = asset_path(name)
            if p:
                snd = pygame.mixer.Sound(p)
            elif name in PRESETS:
                snd = pygame.mixer.Sound(file=io.BytesIO(synth_wav(*PRESETS[name])))
        except Exception as e:
            print("[pgame] звук %s недоступен: %s" % (name, e))
            snd = None
    _sounds[name] = snd
    return snd


def sfx(name, volume=1.0):
    """Короткий звук; без аудио или без mute молчит и не падает."""
    if _audio["mute"]:
        return
    snd = load_sound(name)
    if snd is not None:
        try:
            snd.set_volume(clamp(volume * _audio["volume"], 0, 1))
            snd.play()
        except Exception:
            pass


def music(name, loop=True, volume=None):
    """Фоновая музыка из файла (ogg/mp3/wav); нет файла или аудио = тишина. Повторный вызов с тем же именем не перезапускает."""
    if volume is not None:
        _audio["music"] = clamp(volume, 0, 1)
    if _audio.get("track") == name and pygame.mixer.get_init():
        return
    stop_music()
    p = asset_path(name)
    if not p or _audio["mute"] or not pgkit.audio_ok():
        _audio["track"] = None
        return
    try:
        pygame.mixer.music.load(p)
        pygame.mixer.music.set_volume(_audio["music"] * _audio["volume"])
        pygame.mixer.music.play(-1 if loop else 0)
        _audio["track"] = name
    except Exception as e:
        print("[pgame] музыка %s: %s" % (name, e))
        _audio["track"] = None


def stop_music():
    _audio["track"] = None
    try:
        if pygame.mixer.get_init():
            pygame.mixer.music.stop()
    except Exception:
        pass


def set_volume(v):
    """Общая громкость 0..1 (звуки и музыка)."""
    _audio["volume"] = clamp(float(v), 0, 1)
    try:
        if pygame.mixer.get_init():
            pygame.mixer.music.set_volume(_audio["music"] * _audio["volume"])
    except Exception:
        pass


def set_mute(on=True):
    _audio["mute"] = bool(on)
    try:
        if pygame.mixer.get_init():
            if on:
                pygame.mixer.music.pause()
            else:
                pygame.mixer.music.unpause()
    except Exception:
        pass


def toggle_mute():
    set_mute(not _audio["mute"])
    return _audio["mute"]


def is_muted():
    return _audio["mute"]


SAVE_NAME = ".save.json"
_saves = {}


def save_path(name=None):
    return os.path.join(project_dir(), name or SAVE_NAME)


def load_data(default=None, name=None):
    """Словарь сохранений из JSON в папке проекта (.save.json). Нет файла или он битый = default (или {}). Возвращает живой dict."""
    p = save_path(name)
    if p not in _saves:
        try:
            with open(p, encoding="utf-8") as f:
                d = json.load(f)
            _saves[p] = d if isinstance(d, dict) else {}
        except (OSError, ValueError):
            _saves[p] = dict(default) if isinstance(default, dict) else {}
    return _saves[p]


def save_data(data=None, name=None):
    """Записывает словарь (по умолчанию текущий) в JSON атомарно. False при ошибке записи (только чтение, нет места)."""
    p = save_path(name)
    if data is not None:
        _saves[p] = data
    d = _saves.get(p, {})
    tmp = p + ".tmp"
    try:
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(d, f, ensure_ascii=False)
        os.replace(tmp, p)
        return True
    except (OSError, TypeError, ValueError) as e:
        print("[pgame] сохранение не удалось: %s" % (e,))
        return False


def data_get(key, default=None, name=None):
    return load_data(name=name).get(key, default)


def data_set(key, value, save=True, name=None):
    load_data(name=name)[key] = value
    return save_data(name=name) if save else True


def record(key, score, higher=True, name=None):
    """Рекорд: сохраняет score под ключом key, если он лучше прежнего. True = новый рекорд (первый результат 0 — нет)."""
    old = data_get(key, None, name)
    if old is None or (score > old if higher else score < old):
        data_set(key, score, True, name)
        return old is not None or score != 0   # первый нулевой результат рекордом не считается
    return False


# ---------------------------------------------------------------------------------------------------------------------
# текст

_RU = dict(zip("абвгдеёжзийклмнопрстуфхцчшщъыьэюя", ["a", "b", "v", "g", "d", "e", "e", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p",
                                                    "r", "s", "t", "u", "f", "h", "c", "ch", "sh", "sch", "", "y", "", "e", "yu", "ya"]))
_text_cache = {}


def translit(text):
    """Кириллица латиницей: запасной битмап-шрифт знает только латиницу."""
    out = []
    for ch in str(text):
        low = ch.lower()
        if low in _RU:
            t = _RU[low]
            out.append(t.upper() if ch != low else t)
        else:
            out.append(ch)
    return "".join(out)


def _bscale(size):
    return max(1, int(round(size / 8.0)))


def text_size(text, size=24, bold=False):
    f = pgkit.get_font(size, bold=bold)
    if f is not None:
        try:
            return f.size(str(text))
        except Exception:
            pass
    sc = _bscale(size)
    return max(1, len(translit(text)) * 6 * sc), 7 * sc


def render_text(text, size=24, color=WHITE, bold=False):
    """Surface с одной строкой текста (кэш). pygame.font понимает русский; без него битмап-шрифт с транслитом."""
    key = (text, int(size), tuple(color[:3]), bold)
    s = _text_cache.get(key)
    if s is not None:
        return s
    f = pgkit.get_font(size, bold=bold)
    if f is not None:
        try:
            s = f.render(str(text) or " ", True, color[:3])
        except Exception:
            s = None
    if s is None:
        sc = _bscale(size)
        t = translit(text).upper()
        s = pygame.Surface((max(1, len(t) * 6 * sc), 7 * sc), pygame.SRCALPHA)
        pgkit.draw_text(s, t, (0, 0), color[:3], sc, bitmap=True)
    if len(_text_cache) > 400:
        _text_cache.clear()
    _text_cache[key] = s
    return s


def wrap_text(text, size, maxw):
    """Разбивает текст на строки не шире maxw пикселей (по словам, переводы строк сохраняются)."""
    lines = []
    for para in str(text).split("\n"):
        cur = ""
        for word in para.split(" "):
            test = (cur + " " + word) if cur else word
            if cur and text_size(test, size)[0] > maxw:
                lines.append(cur)
                cur = word
            else:
                cur = test
        lines.append(cur)
    return lines


def draw_text(surf, text, pos, size=24, color=WHITE, anchor="topleft", shadow=None, maxw=None, line_gap=4, bold=False):
    """Рисует текст (в т. ч. многострочный и с переносом по maxw). anchor: topleft, midtop, topright, midleft, center, midright,
    bottomleft, midbottom, bottomright. shadow — цвет тени. Возвращает общий Rect."""
    lines = wrap_text(text, size, maxw) if maxw else str(text).split("\n")
    imgs = [render_text(ln, size, color, bold) for ln in lines]
    lh = max(i.get_height() for i in imgs) + line_gap
    w = max(i.get_width() for i in imgs)
    h = lh * len(imgs) - line_gap
    box = pygame.Rect(0, 0, w, h)
    setattr(box, anchor, (int(pos[0]), int(pos[1])))
    for n, (ln, img) in enumerate(zip(lines, imgs)):
        r = img.get_rect()
        r.top = box.y + n * lh
        r.left = box.left if "left" in anchor else (box.right - r.w if "right" in anchor else box.centerx - r.w // 2)
        if shadow:
            d = max(1, size // 14)
            surf.blit(render_text(ln, size, shadow, bold), (r.x + d, r.y + d))
        surf.blit(img, r)
    return box


# ---------------------------------------------------------------------------------------------------------------------
# анимации, спрайты

class Animation:
    """Кадры (список Surface) с частотой fps. Animation.from_sheet(спрайтшит, w_кадра, h_кадра, fps)."""

    def __init__(self, frames, fps=10, loop=True):
        self.frames = list(frames) or [_placeholder("anim", (16, 16))]
        self.fps, self.loop = fps, loop
        self.t = 0.0
        self.done = False

    @classmethod
    def from_sheet(cls, sheet, fw, fh, fps=10, loop=True, row=None, count=None, scale=1):
        cols, rows = sheet.get_width() // fw, sheet.get_height() // fh
        frames = []
        for r in range(rows):
            if row is not None and r != row:
                continue
            for c in range(cols):
                f = sheet.subsurface((c * fw, r * fh, fw, fh)).copy()
                frames.append(pygame.transform.scale(f, (int(fw * scale), int(fh * scale))) if scale != 1 else f)
        return cls(frames[:count] if count else frames, fps, loop)

    def reset(self):
        self.t, self.done = 0.0, False

    def update(self, dt):
        self.t += dt
        n = len(self.frames)
        if self.loop:
            return
        if self.t * self.fps >= n:
            self.done = True

    @property
    def index(self):
        n = len(self.frames)
        i = int(self.t * self.fps)
        return i % n if self.loop else min(i, n - 1)

    @property
    def image(self):
        return self.frames[self.index]


class Sprite:
    """Спрайт: x, y — ЦЕНТР. image — Surface (нет = цветная фигура size/color/shape). vx, vy — скорость (пикс/с).
    angle — градусы по часовой; scale; alpha 0..255; flip_x; z — порядок рисования в Group; tag — своя метка; radius — для кругов."""

    def __init__(self, image=None, x=0, y=0, size=(32, 32), color=WHITE, shape="rect"):
        self.image = image if image is not None else shape_surface(size, color, shape)
        self.x, self.y = float(x), float(y)
        self.vx = self.vy = 0.0
        self.angle, self.scale, self.alpha = 0.0, 1.0, 255
        self.flip_x, self.visible, self.alive = False, True, True
        self.z, self.tag, self.hit = 0, None, 1.0   # hit — доля размера для хитбокса (0.8 = меньше картинки)
        self.anims, self.anim = {}, None
        self.radius = min(self.image.get_width(), self.image.get_height()) / 2

    @property
    def w(self):
        return self.image.get_width() * self.scale

    @property
    def h(self):
        return self.image.get_height() * self.scale

    @property
    def rect(self):
        w, h = self.w * self.hit, self.h * self.hit
        return pygame.FRect(self.x - w / 2, self.y - h / 2, w, h)

    @property
    def pos(self):
        return (self.x, self.y)

    def add_anim(self, name, anim):
        self.anims[name] = anim
        if self.anim is None:
            self.play(name)
        return anim

    def play(self, name, restart=False):
        a = self.anims.get(name)
        if a is not None and (a is not self.anim or restart):
            self.anim = a
            a.reset()

    def update(self, dt):
        self.x += self.vx * dt
        self.y += self.vy * dt
        if self.anim is not None:
            self.anim.update(dt)
            self.image = self.anim.image

    def collides(self, other):
        return self.rect.colliderect(other.rect)

    def hits_circle(self, other):
        return circles_overlap(self.x, self.y, self.radius * self.hit, other.x, other.y, other.radius * other.hit)

    def distance_to(self, other):
        return dist(self.x, self.y, other.x, other.y)

    def kill(self):
        self.alive = False

    def draw(self, surf, cam=None):
        if not self.visible:
            return
        img = self.image
        if self.flip_x:
            img = pygame.transform.flip(img, True, False)
        if self.scale != 1.0:
            img = pygame.transform.scale(img, (max(1, int(img.get_width() * self.scale)), max(1, int(img.get_height() * self.scale))))
        if self.angle:
            img = pygame.transform.rotate(img, -self.angle)
        if self.alpha < 255:
            img = img.copy()
            img.set_alpha(int(clamp(self.alpha, 0, 255)))
        px, py = cam.apply(self.x, self.y) if cam else (self.x, self.y)
        surf.blit(img, img.get_rect(center=(round(px), round(py))))


class Group:
    """Список спрайтов: update/draw/collide; убитые (alive=False) убираются после update."""

    def __init__(self, *items):
        self.items = list(items)

    def add(self, *sprites):
        self.items.extend(sprites)
        return sprites[0] if len(sprites) == 1 else sprites

    def remove(self, s):
        if s in self.items:
            self.items.remove(s)

    def clear(self):
        self.items = []

    def update(self, dt):
        for s in list(self.items):
            s.update(dt)
        self.items = [s for s in self.items if s.alive]

    def draw(self, surf, cam=None):
        items = sorted(self.items, key=lambda s: s.z) if any(s.z for s in self.items) else self.items
        view = surf.get_rect().inflate(200, 200)
        for s in items:
            if cam is not None:
                px, py = cam.apply(s.x, s.y)
                if not view.collidepoint(px, py):
                    continue
            s.draw(surf, cam)

    def collide(self, sprite):
        """Все спрайты группы, пересекающиеся (AABB) с sprite."""
        r = sprite.rect
        return [s for s in self.items if s is not sprite and s.alive and s.rect.colliderect(r)]

    def collide_group(self, other):
        """Пары (a, b) пересечений между двумя группами."""
        return [(a, b) for a in self.items if a.alive for b in other.collide(a)]

    def __iter__(self):
        return iter(list(self.items))

    def __len__(self):
        return len(self.items)

    def __bool__(self):
        return bool(self.items)


# ---------------------------------------------------------------------------------------------------------------------
# камера, частицы

class Camera:
    """Камера мира: apply(x, y) -> экранные координаты. follow() плавно ведёт за целью, shake() трясёт, bounds=(x0, y0, x1, y1)
    не даёт выйти за карту (если карта меньше экрана — по центру)."""

    def __init__(self, w, h, bounds=None):
        self.w, self.h, self.bounds = w, h, bounds
        self.x = self.y = 0.0
        self.ox = self.oy = 0.0
        self._mag = self._t = self._dur = 0.0

    def resize(self, w, h):
        self.w, self.h = w, h

    def _clamp(self):
        if not self.bounds:
            return
        x0, y0, x1, y1 = self.bounds
        self.x = (x0 + x1 - self.w) / 2 if x1 - x0 <= self.w else clamp(self.x, x0, x1 - self.w)
        self.y = (y0 + y1 - self.h) / 2 if y1 - y0 <= self.h else clamp(self.y, y0, y1 - self.h)

    def look_at(self, tx, ty):
        self.x, self.y = tx - self.w / 2, ty - self.h / 2
        self._clamp()

    def follow(self, tx, ty, dt=None, speed=8.0):
        gx, gy = tx - self.w / 2, ty - self.h / 2
        k = 1.0 if dt is None else min(1.0, speed * dt)
        self.x += (gx - self.x) * k
        self.y += (gy - self.y) * k
        self._clamp()

    def shake(self, mag=8.0, dur=0.3):
        self._mag, self._t, self._dur = mag, dur, max(dur, 1e-3)

    def update(self, dt):
        if self._t > 0:
            self._t -= dt
            k = max(0.0, self._t / self._dur) * self._mag
            self.ox, self.oy = random.uniform(-k, k), random.uniform(-k, k)
        else:
            self.ox = self.oy = 0.0

    def apply(self, x, y):
        return x - self.x + self.ox, y - self.y + self.oy

    def to_world(self, sx, sy):
        return sx + self.x - self.ox, sy + self.y - self.oy

    @property
    def view(self):
        return pygame.Rect(int(self.x), int(self.y), int(self.w), int(self.h))


class Particles:
    """Эмиттер частиц. emit(x, y, n, ...) — вспышка; update(dt); draw(surf, cam). Максимум max_count частиц (запас для телефона)."""

    def __init__(self, max_count=500):
        self.p = []
        self.max_count = max_count

    def emit(self, x, y, n=12, speed=(40, 220), life=(0.3, 0.8), color=YELLOW, size=(2, 5), gravity=0.0, angle=(0, 360),
             fade=True, shrink=True, drag=0.0):
        """color — один цвет или список цветов (выбирается случайно); angle — диапазон градусов (0 = вправо, 270 = вверх)."""
        for _ in range(n):
            if len(self.p) >= self.max_count:
                self.p.pop(0)
            a = math.radians(random.uniform(*angle))
            v = random.uniform(*speed)
            lf = random.uniform(*life)
            c = random.choice(color) if isinstance(color, list) else color
            self.p.append([x, y, math.cos(a) * v, math.sin(a) * v, lf, lf, c, random.uniform(*size), gravity, fade, shrink, drag])

    def update(self, dt):
        alive = []
        for q in self.p:
            q[4] -= dt
            if q[4] <= 0:
                continue
            if q[11]:
                k = max(0.0, 1 - q[11] * dt)
                q[2] *= k
                q[3] *= k
            q[3] += q[8] * dt
            q[0] += q[2] * dt
            q[1] += q[3] * dt
            alive.append(q)
        self.p = alive

    def draw(self, surf, cam=None):
        for x, y, _vx, _vy, left, life, c, sz, _g, fade, shrink, _d in self.p:
            k = left / life
            r = max(1, int(sz * (k if shrink else 1)))
            if cam:
                x, y = cam.apply(x, y)
            col = mix(DARK, c, k) if fade else c
            surf.fill(col, (int(x - r / 2), int(y - r / 2), r, r))

    def __len__(self):
        return len(self.p)


# ---------------------------------------------------------------------------------------------------------------------
# карта тайлов и физика платформера

class TileMap:
    """Карта из ASCII-строк. solid — символы-стены, partial={"_": 0.5} — тайлы пониже (ступеньки). walls=True — за левым и
    правым краем карты стена. Остальные символы (монеты, враги, старт) ищи через find()/take() и не рисуй как тайлы."""

    DEFAULT_COLORS = {"#": (96, 78, 60), "_": (120, 98, 76), "-": (120, 98, 76)}

    def __init__(self, rows, tile=32, solid="#", partial=None, walls=True):
        width = max((len(r) for r in rows), default=1)
        self.rows = [list(r.ljust(width)) for r in rows]
        self.tile, self.solid = tile, set(solid)
        self.partial = dict(partial) if partial is not None else {"_": 0.5}
        self.walls = walls
        self.cols, self.rows_n = width, len(self.rows)
        self.width, self.height = width * tile, len(self.rows) * tile

    def get(self, cx, cy):
        if 0 <= cy < self.rows_n and 0 <= cx < self.cols:
            return self.rows[cy][cx]
        return " "

    def set(self, cx, cy, ch):
        if 0 <= cy < self.rows_n and 0 <= cx < self.cols:
            self.rows[cy][cx] = ch

    def cell_rect(self, cx, cy):
        """Rect твёрдой части клетки или None."""
        ch = self.get(cx, cy)
        t = self.tile
        if ch in self.solid:
            return pygame.FRect(cx * t, cy * t, t, t)
        if ch in self.partial:
            h = t * self.partial[ch]
            return pygame.FRect(cx * t, cy * t + t - h, t, h)
        return None

    def solid_rects(self, rect):
        """Твёрдые прямоугольники, которые пересекаются с rect."""
        t = self.tile
        out = []
        x0, x1 = int(math.floor(rect.left / t)), int(math.floor((rect.right - 1e-6) / t))
        y0, y1 = int(math.floor(rect.top / t)), int(math.floor((rect.bottom - 1e-6) / t))
        for cy in range(y0, y1 + 1):
            for cx in range(x0, x1 + 1):
                if self.walls and (cx < 0 or cx >= self.cols) and cy < self.rows_n:
                    r = pygame.FRect(cx * t, cy * t, t, t)
                else:
                    r = self.cell_rect(cx, cy)
                if r is not None and r.colliderect(rect):
                    out.append(r)
        return out

    def collides(self, rect):
        return bool(self.solid_rects(_r(rect)))

    def is_solid_at(self, px, py):
        return self.collides(pygame.FRect(px, py, 0.01, 0.01))

    def find(self, ch):
        """[(cx, cy)] всех клеток с символом ch."""
        return [(x, y) for y, row in enumerate(self.rows) for x, c in enumerate(row) if c == ch]

    def take(self, ch):
        """Находит символ ch, стирает его с карты и возвращает ЦЕНТРЫ клеток в пикселях [(x, y)] — для спавна монет и врагов."""
        t = self.tile
        res = [(x * t + t / 2, y * t + t / 2) for x, y in self.find(ch)]
        for x, y in self.find(ch):
            self.rows[y][x] = " "
        return res

    def draw(self, surf, cam=None, tiles=None):
        """tiles — {символ: Surface или цвет}. Рисуются только видимые клетки."""
        t = self.tile
        ox, oy = (cam.x - cam.ox, cam.y - cam.oy) if cam else (0, 0)
        sw, sh = surf.get_size()
        x0, x1 = max(0, int(ox // t)), min(self.cols, int((ox + sw) // t) + 1)
        y0, y1 = max(0, int(oy // t)), min(self.rows_n, int((oy + sh) // t) + 1)
        look = dict(self.DEFAULT_COLORS)
        if tiles:
            look.update(tiles)
        for cy in range(y0, y1):
            for cx in range(x0, x1):
                ch = self.rows[cy][cx]
                v = look.get(ch)
                if v is None or ch not in self.solid and ch not in self.partial:
                    continue
                r = self.cell_rect(cx, cy)
                if r is None:
                    continue
                dx, dy = int(r.x - ox), int(r.y - oy)
                if isinstance(v, pygame.Surface):
                    surf.blit(v, (dx, dy), (0, max(0, v.get_height() - int(r.h)), int(r.w), int(r.h)))   # низ картинки для низких тайлов
                else:
                    pygame.draw.rect(surf, v, (dx, dy, int(r.w), int(r.h)))
                    pygame.draw.rect(surf, shade(v, 1.25), (dx, dy, int(r.w), max(2, t // 8)))


class Body:
    """Физика платформера (x, y — ЛЕВЫЙ ВЕРХНИЙ угол, w, h — размер). Гравитация, прыжок с «койот-временем» и буфером нажатия,
    ступеньки до step пикселей, столкновения с TileMap. Используй: body.vx = ...; body.jump(); body.update(tilemap, dt).
    Флаги после update: on_ground, hit_wall (-1/0/1), hit_ceiling, just_jumped, just_landed."""

    def __init__(self, x, y, w, h, gravity=2200.0, max_fall=1400.0, jump_speed=820.0, step=None):
        self.x, self.y, self.w, self.h = float(x), float(y), w, h
        self.vx = self.vy = 0.0
        self.gravity, self.max_fall, self.jump_speed = gravity, max_fall, jump_speed
        self.step = step
        self.coyote_time, self.buffer_time = 0.1, 0.12
        self.on_ground = self.hit_ceiling = self.just_jumped = self.just_landed = False
        self.hit_wall = 0
        self._coyote = self._buffer = 0.0

    @property
    def rect(self):
        return pygame.FRect(self.x, self.y, self.w, self.h)

    @property
    def center(self):
        return (self.x + self.w / 2, self.y + self.h / 2)

    def jump(self):
        """Запросить прыжок (сработает на земле или в течение coyote_time после схода с края; запрос живёт buffer_time)."""
        self._buffer = self.buffer_time

    def cut_jump(self, k=0.5):
        """Отпустили кнопку: прыжок ниже (вызывай, пока тело летит вверх)."""
        if self.vy < 0:
            self.vy *= k

    def update(self, tm, dt):
        was_ground = self.on_ground
        self._buffer -= dt
        self._coyote -= dt
        self.just_jumped = self.just_landed = False
        if self._buffer > 0 and self._coyote > 0:
            self.vy = -self.jump_speed
            self._buffer = self._coyote = 0.0
            self.just_jumped = True
        self.vy = min(self.max_fall, self.vy + self.gravity * dt)
        dx, dy = self.vx * dt, self.vy * dt
        n = max(1, int(math.ceil(max(abs(dx), abs(dy)) / (tm.tile / 2.0))))
        self.on_ground = self.hit_ceiling = False
        self.hit_wall = 0
        step = tm.tile * 0.55 if self.step is None else self.step
        for _ in range(n):
            self._move_x(tm, dx / n, step)
            self._move_y(tm, dy / n)
        if self.on_ground:
            self._coyote = self.coyote_time
            self.just_landed = not was_ground
        return self.just_jumped

    def _move_x(self, tm, dx, step):
        if not dx:
            return
        self.x += dx
        r = self.rect
        for t in tm.solid_rects(r):
            if not r.colliderect(t):
                continue
            lift = r.bottom - t.top
            if 0 < lift <= step and self.vy >= 0:
                up = pygame.FRect(r.x, r.y - lift - 0.01, r.w, r.h)
                if not tm.solid_rects(up):
                    self.y -= lift + 0.01
                    r = self.rect
                    self.on_ground = True
                    continue
            if dx > 0:
                self.x = t.left - self.w
                self.hit_wall = 1
            else:
                self.x = t.right
                self.hit_wall = -1
            self.vx = 0.0
            r = self.rect

    def _move_y(self, tm, dy):
        if not dy:
            return
        self.y += dy
        r = self.rect
        for t in tm.solid_rects(r):
            if not r.colliderect(t):
                continue
            if dy > 0:
                self.y = t.top - self.h
                self.on_ground = True
            else:
                self.y = t.bottom
                self.hit_ceiling = True
            self.vy = 0.0
            r = self.rect


# ---------------------------------------------------------------------------------------------------------------------
# касания

class Touch:
    """Один палец (или мышь, id = -1). Координаты виртуальные. kind: down | move | up. owner — виджет, захвативший касание."""

    def __init__(self, tid, x, y, now):
        self.id, self.x, self.y = tid, x, y
        self.sx, self.sy, self.px, self.py = x, y, x, y
        self.t0, self.kind, self.owner = now, "down", None
        self.dx = self.dy = 0.0

    def move(self, x, y):
        self.px, self.py, self.x, self.y = self.x, self.y, x, y
        self.dx, self.dy = x - self.px, y - self.py

    @property
    def dist(self):
        return dist(self.sx, self.sy, self.x, self.y)

    @property
    def total(self):
        return (self.x - self.sx, self.y - self.sy)


class Widget:
    """База виджетов интерфейса и сенсорного управления. layout — функция g -> значение: пересчитывается каждый кадр
    (положение под размер экрана): Button(..., layout=lambda g: (20, g.H - 100, 200, 70))."""
    modal = False

    def __init__(self, layout=None):
        self.visible = self.enabled = True
        self.layout = layout
        self.scene = None

    def apply_layout(self, v):
        pass

    def relayout(self):
        g = current()
        if self.layout and g:
            self.apply_layout(self.layout(g))

    def handle(self, kind, t):
        return False

    def on_key(self, key, down):
        pass

    def update(self, dt):
        self.relayout()

    def draw(self, surf):
        pass

    def end_frame(self):
        pass


_disc_cache = {}


def _disc(radius, color, alpha, ring=0):
    key = (int(radius), tuple(color[:3]), alpha, ring)
    s = _disc_cache.get(key)
    if s is None:
        r = max(2, int(radius))
        s = pygame.Surface((r * 2, r * 2), pygame.SRCALPHA)
        pygame.draw.circle(s, (*color[:3], alpha), (r, r), r, ring)
        _disc_cache[key] = s
    return s


class Joystick(Widget):
    """Плавающий виртуальный джойстик: появляется там, где коснулись внутри zone (по умолчанию левая нижняя половина экрана).
    value -> (x, y) от -1 до 1 (на десктопе — ещё стрелки/WASD). floating=False — фиксированный на месте pos."""

    def __init__(self, zone=None, radius=70, floating=True, deadzone=0.15, keys=True, pos=None, layout=None):
        super().__init__(layout)
        self.zone, self.radius, self.floating, self.deadzone, self.keys, self.pos = zone, radius, floating, deadzone, keys, pos
        self.touch = None
        self.vec = (0.0, 0.0)
        self.base = (0, 0)

    def apply_layout(self, v):
        self.zone = pygame.Rect(v)

    def _zone(self):
        if self.zone is not None:
            return pygame.Rect(self.zone)
        g = current()
        return pygame.Rect(0, int(g.H * 0.45), int(g.W * 0.55), int(g.H * 0.55))

    def _home(self):
        if self.pos is not None:
            return self.pos
        z = self._zone()
        return (z.left + self.radius * 1.6, z.bottom - self.radius * 1.8)

    def _calc(self, t):
        dx, dy = t.x - self.base[0], t.y - self.base[1]
        d = math.hypot(dx, dy)
        k = min(1.0, d / self.radius)
        if d < 1e-6 or k < self.deadzone:
            self.vec = (0.0, 0.0)
        else:
            self.vec = (dx / d * k, dy / d * k)
        if self.floating and d > self.radius * 1.6:   # палец ушёл далеко: база подтягивается следом
            self.base = (t.x - dx / d * self.radius * 1.6, t.y - dy / d * self.radius * 1.6)

    def handle(self, kind, t):
        if kind == "down":
            if self.touch is None and self._zone().collidepoint(t.x, t.y):
                self.touch = t
                self.base = (t.x, t.y) if self.floating else self._home()
                self._calc(t)
                return True
            return False
        if t is self.touch:
            if kind == "move":
                self._calc(t)
            else:
                self.touch, self.vec = None, (0.0, 0.0)
        return True

    @property
    def value(self):
        if self.touch is not None:
            return self.vec
        g = current()
        return g.axis() if (self.keys and g) else (0.0, 0.0)

    @property
    def active(self):
        return self.touch is not None

    def draw(self, surf):
        if not self.visible:
            return
        if self.touch is None:
            if self.floating:
                return
            bx, by = self._home()
            vx = vy = 0.0
        else:
            bx, by = self.base
            vx, vy = self.vec
        r = self.radius
        surf.blit(_disc(r, WHITE, 40), (bx - r, by - r))
        surf.blit(_disc(r, WHITE, 90, 3), (bx - r, by - r))
        kr = r * 0.45
        surf.blit(_disc(kr, WHITE, 150), (bx + vx * r - kr, by + vy * r - kr))


class TouchButton(Widget):
    """Круглая кнопка на экране (A/B). down — удерживается, pressed/released — сработало в этом кадре. key — клавиша на десктопе.
    pos — центр (x, y) или функция g -> (x, y)."""

    def __init__(self, label="A", pos=(0, 0), radius=52, color=GREEN, key=None, layout=None):
        super().__init__(layout if layout else (pos if callable(pos) else None))
        self.label, self.radius, self.color, self.key = label, radius, color, key
        self.pos = pos if not callable(pos) else (0, 0)
        self.touch = None
        self.key_held = False
        self.pressed = self.released = False

    def apply_layout(self, v):
        self.pos = tuple(v)

    @property
    def down(self):
        return self.touch is not None or self.key_held

    def handle(self, kind, t):
        if kind == "down":
            if self.touch is None and dist(t.x, t.y, *self.pos) <= self.radius * 1.3:
                self.touch = t
                self.pressed = True
                return True
            return False
        if kind == "up" and t is self.touch:
            self.touch = None
            self.released = True
        return True

    def on_key(self, key, down):
        if self.key is not None and key == self.key:
            if down and not self.key_held:
                self.pressed = True
            if not down and self.key_held:
                self.released = True
            self.key_held = down

    def end_frame(self):
        self.pressed = self.released = False

    def draw(self, surf):
        if not self.visible:
            return
        x, y = self.pos
        r = self.radius
        col = shade(self.color, 0.75) if self.down else self.color
        surf.blit(_disc(r, col, 150 if not self.down else 210), (x - r, y - r))
        surf.blit(_disc(r, WHITE, 140, 3), (x - r, y - r))
        draw_text(surf, self.label, (x, y), int(r * 0.9), WHITE, "center")


class DPad(Widget):
    """Крестовина: value -> (x, y) из -1/0/1; left/right/up/down. Палец можно вести по крестовине. pos — центр или функция."""

    def __init__(self, pos=(0, 0), size=170, keys=True, layout=None):
        super().__init__(layout if layout else (pos if callable(pos) else None))
        self.pos = pos if not callable(pos) else (0, 0)
        self.size, self.keys = size, keys
        self.touch = None
        self.vec = (0, 0)

    def apply_layout(self, v):
        self.pos = tuple(v)

    def _calc(self, t):
        dx, dy = t.x - self.pos[0], t.y - self.pos[1]
        if math.hypot(dx, dy) < self.size * 0.12:
            self.vec = (0, 0)
        elif abs(dx) > abs(dy):
            self.vec = (sign(dx), 0)
        else:
            self.vec = (0, sign(dy))

    def handle(self, kind, t):
        if kind == "down":
            if self.touch is None and abs(t.x - self.pos[0]) <= self.size * 0.6 and abs(t.y - self.pos[1]) <= self.size * 0.6:
                self.touch = t
                self._calc(t)
                return True
            return False
        if t is self.touch:
            if kind == "move":
                self._calc(t)
            else:
                self.touch, self.vec = None, (0, 0)
        return True

    @property
    def value(self):
        if self.touch is not None:
            return self.vec
        g = current()
        if self.keys and g:
            ax, ay = g.axis()
            return (sign(ax), sign(ay))
        return (0, 0)

    left = property(lambda s: s.value[0] < 0)
    right = property(lambda s: s.value[0] > 0)
    up = property(lambda s: s.value[1] < 0)
    down = property(lambda s: s.value[1] > 0)

    def draw(self, surf):
        if not self.visible:
            return
        x, y = self.pos
        a = self.size // 3
        vx, vy = self.value
        for dx, dy in ((-1, 0), (1, 0), (0, -1), (0, 1)):
            on = (dx, dy) == (vx, vy)
            r = pygame.Rect(0, 0, a, a)
            r.center = (x + dx * a, y + dy * a)
            s = pygame.Surface(r.size, pygame.SRCALPHA)
            pygame.draw.rect(s, (255, 255, 255, 170 if on else 70), s.get_rect(), border_radius=a // 4)
            surf.blit(s, r)
            pts = [(r.centerx + dx * a * 0.25 - dy * a * 0.2, r.centery + dy * a * 0.25 - dx * a * 0.2),
                   (r.centerx + dx * a * 0.25 + dy * a * 0.2, r.centery + dy * a * 0.25 + dx * a * 0.2),
                   (r.centerx - dx * a * 0.2, r.centery - dy * a * 0.2)]
            pygame.draw.polygon(surf, (255, 255, 255, 255), pts)


# ---------------------------------------------------------------------------------------------------------------------
# интерфейс

_panel_cache = {}


def draw_panel(surf, rect, color=(30, 33, 52), border=(95, 102, 140), radius=16, alpha=235):
    rect = pygame.Rect(rect)
    key = (rect.w, rect.h, tuple(color[:3]), tuple(border[:3]) if border else None, radius, alpha)
    s = _panel_cache.get(key)
    if s is None:
        s = pygame.Surface(rect.size, pygame.SRCALPHA)
        pygame.draw.rect(s, (*color[:3], alpha), s.get_rect(), border_radius=radius)
        if border:
            pygame.draw.rect(s, (*border[:3], 255), s.get_rect(), 3, border_radius=radius)
        if len(_panel_cache) > 60:
            _panel_cache.clear()
        _panel_cache[key] = s
    surf.blit(s, rect)


class Panel(Widget):
    """Подложка-плашка (необязательный заголовок title)."""

    def __init__(self, rect, color=(30, 33, 52), border=(95, 102, 140), radius=16, alpha=235, title=None, size=28, layout=None):
        super().__init__(layout)
        self.rect = pygame.Rect(rect)
        self.color, self.border, self.radius, self.alpha, self.title, self.size = color, border, radius, alpha, title, size

    def apply_layout(self, v):
        self.rect = pygame.Rect(v)

    def draw(self, surf):
        if not self.visible:
            return
        draw_panel(surf, self.rect, self.color, self.border, self.radius, self.alpha)
        if self.title:
            draw_text(surf, self.title, (self.rect.centerx, self.rect.y + 14), self.size, WHITE, "midtop", shadow=BLACK)


class Label(Widget):
    """Текст. text — строка или функция без аргументов (lambda: "Счёт %d" % score). pos — точка привязки anchor."""

    def __init__(self, text, pos=(0, 0), size=28, color=WHITE, anchor="center", shadow=True, maxw=None, layout=None):
        super().__init__(layout)
        self.text, self.pos, self.size, self.color = text, tuple(pos), size, color
        self.anchor, self.shadow, self.maxw = anchor, shadow, maxw

    def apply_layout(self, v):
        self.pos = tuple(v)

    def draw(self, surf):
        if not self.visible:
            return
        t = self.text() if callable(self.text) else self.text
        draw_text(surf, t, self.pos, self.size, self.color, self.anchor, BLACK if self.shadow else None, self.maxw)


class Button(Widget):
    """Кнопка: Button("Играть", (x, y, w, h), on_click, color=GREEN). Зелёная — принять/купить, красная — отклонить/отмена.
    key — клавиша на десктопе (например pygame.K_SPACE)."""

    def __init__(self, text, rect, on_click=None, color=GREEN, size=30, key=None, layout=None):
        super().__init__(layout)
        self.text, self.rect, self.on_click, self.color, self.size, self.key = text, pygame.Rect(rect), on_click, color, size, key
        self.pressed = False
        self.touch = None

    def apply_layout(self, v):
        self.rect = pygame.Rect(v)

    def handle(self, kind, t):
        if kind == "down":
            if self.rect.collidepoint(t.x, t.y):
                self.touch, self.pressed = t, True
                return True
            return False
        if kind == "move":
            self.pressed = self.rect.collidepoint(t.x, t.y)
        elif kind == "up":
            hit = self.pressed and self.rect.collidepoint(t.x, t.y)
            self.touch, self.pressed = None, False
            if hit:
                self.click()
        return True

    def click(self):
        sfx("click", 0.6)
        if self.on_click:
            self.on_click()

    def on_key(self, key, down):
        if self.key is not None and key == self.key and down and self.visible and self.enabled:
            self.click()

    def draw(self, surf):
        if not self.visible:
            return
        col = GRAY if not self.enabled else (shade(self.color, 0.8) if self.pressed else self.color)
        r = self.rect.move(0, 3 if self.pressed else 0)
        pygame.draw.rect(surf, shade(col, 0.55), self.rect.move(0, 5), border_radius=14)
        pygame.draw.rect(surf, col, r, border_radius=14)
        pygame.draw.rect(surf, shade(col, 1.3), r, 2, border_radius=14)
        draw_text(surf, self.text() if callable(self.text) else self.text, r.center, self.size, WHITE, "center", shadow=shade(col, 0.4))


class ProgressBar(Widget):
    """Полоса: value от 0 до 1 (или get — функция). text — подпись поверх."""

    def __init__(self, rect, value=1.0, color=GREEN, bg=(40, 42, 60), text=None, layout=None):
        super().__init__(layout)
        self.rect, self.value, self.color, self.bg, self.text = pygame.Rect(rect), value, color, bg, text

    def apply_layout(self, v):
        self.rect = pygame.Rect(v)

    def draw(self, surf):
        if not self.visible:
            return
        v = self.value() if callable(self.value) else self.value
        v = clamp(v, 0.0, 1.0)
        pygame.draw.rect(surf, self.bg, self.rect, border_radius=self.rect.h // 2)
        if v > 0:
            w = max(self.rect.h, int(self.rect.w * v))
            pygame.draw.rect(surf, self.color, (self.rect.x, self.rect.y, w, self.rect.h), border_radius=self.rect.h // 2)
        pygame.draw.rect(surf, shade(self.bg, 2.0), self.rect, 2, border_radius=self.rect.h // 2)
        if self.text:
            draw_text(surf, self.text() if callable(self.text) else self.text, self.rect.center, max(12, self.rect.h - 8), WHITE, "center", shadow=BLACK)


class Dialog(Widget):
    """Модальное окно: Dialog("Заголовок", "Текст", [("Да", fn, GREEN), ("Нет", None, RED)]). Закрывается после нажатия на кнопку.
    Создавай через Scene.dialog(...)."""
    modal = True

    def __init__(self, title, text, buttons=None, size=28):
        super().__init__()
        self.title, self.text, self.size = title, text, size
        self.buttons = [Button(b[0], (0, 0, 10, 10), self._wrap(b[1]), b[2] if len(b) > 2 else GREEN, size - 2)
                        for b in (buttons or [("OK", None, GREEN)])]
        self.active = None
        self.rect = pygame.Rect(0, 0, 10, 10)

    def _wrap(self, fn):
        def go():
            self.close()
            if fn:
                fn()
        return go

    def close(self):
        if self.scene is not None:
            self.scene.remove(self)

    def _layout(self):
        g = current()
        w = int(min(g.W - 40, 480))
        lines = wrap_text(self.text, self.size, w - 48)
        th = len(lines) * (self.size + 8)
        h = 70 + th + 30 + 70 + 20
        self.rect = pygame.Rect(0, 0, w, h)
        self.rect.center = (g.W // 2, g.H // 2)
        n = len(self.buttons)
        bw = (w - 48 - (n - 1) * 16) // n
        for i, b in enumerate(self.buttons):
            b.rect = pygame.Rect(self.rect.x + 24 + i * (bw + 16), self.rect.bottom - 90, bw, 64)
        self._lines = lines

    def update(self, dt):
        self._layout()

    def handle(self, kind, t):
        if not hasattr(self, "_lines"):
            self._layout()
        if kind == "down":
            for b in self.buttons:
                if b.handle("down", t):
                    self.active = b
                    break
            return True
        if self.active is not None:
            b = self.active
            if kind == "up":
                self.active = None
            b.handle(kind, t)
        return True

    def draw(self, surf):
        if not hasattr(self, "_lines"):
            self._layout()
        dim = pygame.Surface(surf.get_size(), pygame.SRCALPHA)
        dim.fill((0, 0, 0, 150))
        surf.blit(dim, (0, 0))
        draw_panel(surf, self.rect)
        draw_text(surf, self.title, (self.rect.centerx, self.rect.y + 20), self.size + 8, YELLOW, "midtop", shadow=BLACK)
        for i, ln in enumerate(self._lines):
            draw_text(surf, ln, (self.rect.centerx, self.rect.y + 75 + i * (self.size + 8)), self.size, WHITE, "midtop")
        for b in self.buttons:
            b.draw(surf)


# ---------------------------------------------------------------------------------------------------------------------
# сцена и игра

class Scene:
    """Сцена (экран игры). Переопредели нужные методы; super().__init__() вызывать не обязательно.
      on_enter() / on_exit()      вошли в сцену / вышли (убрали из стека)
      on_pause() / on_resume()    игра на паузе (потеря фокуса) / продолжили
      update(dt)                  логика, dt в секундах
      draw(surf)                  рисование на виртуальный экран surf (размер self.W x self.H)
      on_touch(kind, t)           касание вне виджетов: kind = down | move | up, t — Touch (x, y — виртуальные)
      on_tap(x, y)                короткое касание;  on_swipe(direction, t) — свайп "left" | "right" | "up" | "down"
      on_key(key, down)           клавиатура (десктоп)
      on_back() -> bool           Back/Escape: True = обработали сами (меню паузы), иначе сцена закрывается
      on_resize(w, h)             изменился размер виртуального экрана
    Атрибуты: game, ui (виджеты), timers, tweens, bg (цвет фона), transparent (рисовать сцену под ней, как оверлей)."""
    bg = (18, 20, 32)
    transparent = False

    def __new__(cls, *a, **k):
        self = object.__new__(cls)
        self.game = None
        self.ui = []
        self.timers = Timers()
        self.tweens = Tweens()
        return self

    @property
    def W(self):
        return self.game.W

    @property
    def H(self):
        return self.game.H

    def add(self, widget):
        widget.scene = self
        self.ui.append(widget)
        widget.relayout()
        return widget

    def remove(self, widget):
        if widget in self.ui:
            self.ui.remove(widget)
        widget.scene = None

    def dialog(self, title, text, buttons=None):
        return self.add(Dialog(title, text, buttons))

    def after(self, delay, fn):
        return self.timers.after(delay, fn)

    def every(self, interval, fn, times=None):
        return self.timers.every(interval, fn, times)

    def tween(self, target, to, dur=0.5, easing="out_quad", delay=0.0, on_done=None):
        return self.tweens.add(target, to, dur, easing, delay, on_done)

    def on_enter(self):
        pass

    def on_exit(self):
        pass

    def on_pause(self):
        pass

    def on_resume(self):
        pass

    def update(self, dt):
        pass

    def draw(self, surf):
        pass

    def on_touch(self, kind, t):
        pass

    def on_tap(self, x, y):
        pass

    def on_swipe(self, direction, t):
        pass

    def on_key(self, key, down):
        pass

    def on_back(self):
        return False

    def on_resize(self, w, h):
        pass


_current = [None]


def current():
    """Текущая Game (одна на процесс)."""
    return _current[0]


def _ev(name):
    return getattr(pygame, name, -12345)


class Game:
    """Окно и главный цикл. size — виртуальное разрешение (ширина, высота), всё рисуется в нём и масштабируется на экран.
    mode="letterbox": чёрные поля сохраняют пропорции; mode="expand": ширина фиксирована, высота растягивается под пропорции
    экрана (границы 0.75x-1.6x от size[1]) — без полей, рисуй относительно self.W/self.H.
    window — размер окна на десктопе (на телефоне всегда весь экран). fps — предел кадров. show_fps — оверлей FPS (F3 или 5 касаний
    в левом верхнем углу). pause_on_blur — пауза при потере фокуса. smooth=None: сглаживать, если масштаб нецелый."""

    TAP_TIME, SWIPE_TIME = 0.45, 0.7

    def __init__(self, title="Игра", size=(540, 960), mode="letterbox", fps=60, bg=BLACK, window=(480, 800), show_fps=False,
                 max_dt=0.05, pause_on_blur=True, smooth=None):
        pygame.init()
        env = os.environ.get("PG_WINDOW", "")        # PG_WINDOW=1080x2400: размер окна на десктопе (тесты, проверка разных экранов)
        if "x" in env:
            try:
                window = tuple(int(v) for v in env.lower().split("x"))[:2]
            except ValueError:
                pass
        pgkit.open_screen(window)
        try:
            pygame.display.set_caption(str(title))
        except Exception:
            pass
        self.title, self.base, self.mode, self.fps, self.bg = title, tuple(size), mode, fps, bg
        self.max_dt, self.pause_on_blur, self.smooth = max_dt, pause_on_blur, smooth
        self.show_fps = show_fps
        self.clock = pygame.time.Clock()
        self.stack = []
        self.touches = {}
        self.keys = set()
        self.running = False
        self.paused = False
        self.time = 0.0
        self.frame = 0
        self.fixed_dt = None
        self.W, self.H = self.base
        self.surface = pygame.Surface(self.base)
        self._scaled = None
        self._geom = None
        self._shake = [0.0, 0.0, 0.0]
        self._corner = []
        _current[0] = self
        self._layout()

    # --- геометрия ---------------------------------------------------------------------------------------------------
    def _layout(self):
        scr = pygame.display.get_surface()
        dw, dh = scr.get_size()
        if self._geom == (dw, dh):
            return
        self._geom = (dw, dh)
        bw, bh = self.base
        if self.mode == "expand":
            w, h = bw, int(clamp(round(bw * dh / max(1, dw)), bh * 0.75, bh * 1.6))
        else:
            w, h = bw, bh
        self.scale = min(dw / w, dh / h)
        self.vw, self.vh = max(1, int(round(w * self.scale))), max(1, int(round(h * self.scale)))
        self.ox, self.oy = (dw - self.vw) // 2, (dh - self.vh) // 2
        self.dw, self.dh = dw, dh
        if (w, h) != (self.W, self.H) or self.surface.get_size() != (w, h):
            self.W, self.H = w, h
            self.surface = pygame.Surface((w, h))
            for sc in self.stack:
                sc.on_resize(w, h)
        self._scaled = None

    def to_virtual(self, px, py):
        """Пиксели окна -> виртуальные координаты."""
        return (px - self.ox) / self.scale, (py - self.oy) / self.scale

    def to_screen(self, x, y):
        return x * self.scale + self.ox, y * self.scale + self.oy

    # --- сцены -------------------------------------------------------------------------------------------------------
    @property
    def scene(self):
        return self.stack[-1] if self.stack else None

    def push(self, scene):
        scene.game = self
        self.stack.append(scene)
        scene.on_enter()
        return scene

    def pop(self):
        if not self.stack:
            return None
        sc = self.stack.pop()
        self._release_touches(sc)
        sc.on_exit()
        if self.stack:
            self.stack[-1].on_resume()
        return sc

    def replace(self, scene):
        if self.stack:
            sc = self.stack.pop()
            self._release_touches(sc)
            sc.on_exit()
        return self.push(scene)

    def quit(self):
        self.running = False

    def pause(self):
        if not self.paused:
            self.paused = True
            if self.scene:
                self.scene.on_pause()

    def resume(self):
        if self.paused:
            self.paused = False
            self.keys.clear()
            self._release_touches(None)
            if self.scene:
                self.scene.on_resume()

    def shake(self, mag=10.0, dur=0.3):
        """Тряска всего экрана (в виртуальных пикселях)."""
        self._shake = [mag, dur, max(dur, 1e-3)]

    # --- ввод --------------------------------------------------------------------------------------------------------
    def key_down(self, key):
        return key in self.keys

    def axis(self):
        """(x, y) из стрелок и WASD, от -1 до 1."""
        k = self.keys
        x = (pygame.K_RIGHT in k or pygame.K_d in k) - (pygame.K_LEFT in k or pygame.K_a in k)
        y = (pygame.K_DOWN in k or pygame.K_s in k) - (pygame.K_UP in k or pygame.K_w in k)
        return (float(x), float(y))

    @property
    def touch_count(self):
        return len(self.touches)

    @property
    def pointer(self):
        """Самое старое активное касание или None."""
        return next(iter(self.touches.values()), None)

    def fake_touch(self, kind, x, y, tid=1):
        """Кладёт в очередь настоящее событие касания в виртуальных координатах (для тестов и автодемо)."""
        px, py = self.to_screen(x, y)
        nx, ny = px / self.dw, py / self.dh
        t = {"down": pygame.FINGERDOWN, "move": pygame.FINGERMOTION, "up": pygame.FINGERUP}[kind]
        pygame.event.post(pygame.event.Event(t, x=nx, y=ny, dx=0.0, dy=0.0, touch_id=1, finger_id=tid, pressure=1.0))

    def _targets(self):
        sc = self.scene
        ws = [w for w in reversed(sc.ui) if w.visible and w.enabled] if sc else []
        for w in ws:
            if w.modal:
                return [w]
        return ws

    def _release_touches(self, scene):
        """Отпускает все касания (смена сцены, пауза), чтобы джойстик не залипал."""
        for t in list(self.touches.values()):
            if t.owner is not None:
                t.owner.handle("up", t)
        self.touches.clear()

    def _pointer(self, kind, tid, px, py):
        x, y = self.to_virtual(px, py)
        sc = self.scene
        if sc is None:
            return
        if kind == "down":
            t = Touch(tid, x, y, self.time)
            self.touches[tid] = t
            if x < 70 and y < 70:
                self._corner = [c for c in self._corner if self.time - c < 2.0] + [self.time]
                if len(self._corner) >= 5:
                    self.show_fps = not self.show_fps
                    self._corner = []
            for w in self._targets():
                if w.handle("down", t):
                    t.owner = w
                    break
            if t.owner is None:
                sc.on_touch("down", t)
            return
        t = self.touches.get(tid)
        if t is None:
            return
        t.move(x, y)
        t.kind = kind
        if kind == "move":
            if t.owner is not None:
                t.owner.handle("move", t)
            else:
                sc.on_touch("move", t)
            return
        del self.touches[tid]
        if t.owner is not None:
            t.owner.handle("up", t)
            return
        sc.on_touch("up", t)
        d, dur = t.dist, self.time - t.t0
        if d <= max(20.0, self.W * 0.04) and dur <= self.TAP_TIME:
            sc.on_tap(t.x, t.y)
        elif d >= max(40.0, self.W * 0.08) and dur <= self.SWIPE_TIME:
            dx, dy = t.total
            sc.on_swipe(("right" if dx > 0 else "left") if abs(dx) > abs(dy) else ("down" if dy > 0 else "up"), t)

    def _back(self):
        sc = self.scene
        if sc is not None and sc.on_back():
            return
        self.pop()
        if not self.stack:
            self.running = False

    def _events(self, events):
        for e in events:
            et = e.type
            if et == pygame.QUIT:
                if pgkit.on_android():
                    self._back()  # на Android Back приходит как QUIT
                else:
                    self.running = False
            elif et == pygame.KEYDOWN:
                if e.key in (pygame.K_ESCAPE, getattr(pygame, "K_AC_BACK", -1)):
                    self._back()
                elif e.key == pygame.K_F3:
                    self.show_fps = not self.show_fps
                else:
                    self.keys.add(e.key)
                    if self.scene and not self.paused:
                        self.scene.on_key(e.key, True)
                        for w in list(self.scene.ui):
                            w.on_key(e.key, True)
            elif et == pygame.KEYUP:
                self.keys.discard(e.key)
                if self.scene and not self.paused:
                    self.scene.on_key(e.key, False)
                    for w in list(self.scene.ui):
                        w.on_key(e.key, False)
            elif et in (_ev("WINDOWFOCUSLOST"), _ev("WINDOWMINIMIZED"), _ev("APP_WILLENTERBACKGROUND")):
                if self.pause_on_blur:
                    self.pause()
            elif et in (_ev("WINDOWFOCUSGAINED"), _ev("WINDOWRESTORED"), _ev("APP_DIDENTERFOREGROUND")):
                if self.paused:
                    self.resume()
            elif self.paused:
                if et in (pygame.FINGERDOWN, pygame.MOUSEBUTTONDOWN):
                    self.resume()   # касание снимает ручную паузу
            elif et in (pygame.FINGERDOWN, pygame.FINGERMOTION, pygame.FINGERUP):
                kind = "down" if et == pygame.FINGERDOWN else ("up" if et == pygame.FINGERUP else "move")
                self._pointer(kind, e.finger_id, e.x * self.dw, e.y * self.dh)
            elif et == pygame.MOUSEBUTTONDOWN and not getattr(e, "touch", False) and e.button == 1:
                self._pointer("down", -1, e.pos[0], e.pos[1])
            elif et == pygame.MOUSEMOTION and not getattr(e, "touch", False) and e.buttons[0]:
                self._pointer("move", -1, e.pos[0], e.pos[1])
            elif et == pygame.MOUSEBUTTONUP and not getattr(e, "touch", False) and e.button == 1:
                self._pointer("up", -1, e.pos[0], e.pos[1])

    # --- кадр --------------------------------------------------------------------------------------------------------
    def _update(self, dt):
        sc = self.scene
        if sc is None:
            return
        self.time += dt
        for step in (sc.timers.update, sc.tweens.update):
            step(dt)
            if self.scene is not sc:
                return
        for w in list(sc.ui):
            w.update(dt)
        sc.update(dt)
        for w in list(sc.ui):
            w.end_frame()
        if self._shake[1] > 0:
            self._shake[1] -= dt

    def _draw_scene(self, sc):
        if sc.bg is not None:
            self.surface.fill(sc.bg)
        sc.draw(self.surface)
        for w in sc.ui:
            if w.visible and not w.modal:
                w.draw(self.surface)
        for w in sc.ui:
            if w.visible and w.modal:
                w.draw(self.surface)

    def _draw(self):
        i = len(self.stack) - 1
        while i > 0 and self.stack[i].transparent:
            i -= 1
        for sc in self.stack[max(i, 0):]:
            self._draw_scene(sc)
        if self.paused:
            dim = pygame.Surface((self.W, self.H), pygame.SRCALPHA)
            dim.fill((0, 0, 0, 150))
            self.surface.blit(dim, (0, 0))
            draw_text(self.surface, "Пауза", (self.W // 2, self.H // 2), 56, WHITE, "center", shadow=BLACK)
        if self.show_fps:
            draw_text(self.surface, "%d FPS" % round(self.clock.get_fps()), (8, 6), 22, YELLOW, "topleft", shadow=BLACK)

    def _present(self):
        scr = pygame.display.get_surface()
        sm = self.smooth if self.smooth is not None else abs(self.scale - round(self.scale)) > 0.01
        if self._scaled is None or self._scaled.get_size() != (self.vw, self.vh):
            self._scaled = pygame.Surface((self.vw, self.vh))
        if (self.vw, self.vh) == (self.W, self.H):
            src = self.surface
        else:
            (pygame.transform.smoothscale if sm else pygame.transform.scale)(self.surface, (self.vw, self.vh), self._scaled)
            src = self._scaled
        ox, oy = self.ox, self.oy
        if self._shake[1] > 0:
            k = self._shake[1] / self._shake[2] * self._shake[0] * self.scale
            ox += int(random.uniform(-k, k))
            oy += int(random.uniform(-k, k))
        if ox or oy or self.ox or self.oy:
            scr.fill(self.bg)
        scr.blit(src, (ox, oy))

    def screenshot(self, path):
        """Сохраняет текущий виртуальный кадр в файл (png/bmp). False при ошибке."""
        try:
            pygame.image.save(self.surface, path)
            return True
        except Exception as e:
            print("[pgame] скриншот не удался: %s" % (e,))
            return False

    def run(self, scene=None, frames=None, hook=None, fixed_dt=None):
        """Главный цикл. frames — остановиться через N кадров (иначе env PG_FRAMES, 0 = без предела); hook(game, n) вызывается в
        начале каждого кадра (тесты вкладывают касания); fixed_dt — постоянный dt вместо реального (и без ожидания fps)."""
        if scene is not None:
            self.push(scene)
        if not self.stack:
            raise ValueError("Game.run: нет сцены (передай Game.run(MyScene()) или сделай push)")
        limit = frames if frames is not None else (pgkit.max_frames() or None)
        self.fixed_dt = fixed_dt
        self.running = True
        n = 0
        while self.running and self.stack:
            if limit is not None and n >= limit:
                break
            real = self.clock.tick(15 if self.paused else (0 if fixed_dt else self.fps)) / 1000.0
            dt = fixed_dt if fixed_dt else min(real, self.max_dt)
            if hook:
                hook(self, n)
            self._layout()
            self._events(pygame.event.get())   # каждый кадр: через эти вызовы приходит горячий перезапуск
            if not self.paused and self.stack:
                self._update(dt)
            if self.stack:
                self._draw()
                self._present()
            pygame.display.flip()
            n += 1
            self.frame = n
        return n
