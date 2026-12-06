#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Self-test of the scorer: hand-written good answers must pass, bad ones must fail on the expected check.
Developer: @yfeeeee.   Run: python3 tools/ai/eval/selftest.py   (no model needed)"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import score  # noqa: E402

with open(os.path.join(HERE, "tasks.json"), encoding="utf-8") as f:
    TASKS = {t["id"]: t for t in json.load(f)}

CASES = []  # (task id, answer text, extra resp fields, expected: None = must pass, or name of the check that must fail)


def good(tid, text, **kw):
    CASES.append((tid, text, kw, None))


def bad(tid, text, fail, **kw):
    CASES.append((tid, text, kw, fail))


def fence(lang, code):
    return "```" + lang + "\n" + code.strip("\n") + "\n```"


# ---------------- web ----------------
PAGE = """<!DOCTYPE html>
<html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Визитка</title><style>body{font-family:sans-serif}.btn{padding:8px}</style></head>
<body><h1>Иван</h1><p>Разработчик</p><a href="https://github.com/x">GitHub</a> <a href="https://t.me/x">Telegram</a>
<button class="btn">Написать мне</button></body></html>"""
good("web_card", fence("html", PAGE))
bad("web_card", fence("html", PAGE.replace("<h1>Иван</h1>", "<h1>Иван")), "syntax_html")        # <body> never closed
bad("web_card", fence("html", PAGE.replace('<meta name="viewport" content="width=device-width, initial-scale=1">', "")), "must:<meta[^>]+viewport")
bad("web_card", "Вот страница:\n" + fence("html", PAGE) + "\nГотово, открой её в браузере и проверь, как всё выглядит, а потом напиши мне, что поменять.", "no_prose")
bad("web_card", fence("html", PAGE)[:-5], "not_truncated")                                        # unclosed fence
bad("web_card", fence("html", PAGE), "not_truncated", hit_limit=True)

TIMER = """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width"><style>b{font-size:3em}</style></head>
<body><input id="s" type="number"><button id="go">Старт</button><b id="out">0</b>
<script>
let t = null;
document.getElementById('go').addEventListener('click', () => {
  let n = +document.getElementById('s').value;
  clearInterval(t);
  t = setInterval(() => { n--; document.getElementById('out').textContent = n > 0 ? n : 'Время вышло'; if (n <= 0) clearInterval(t); }, 1000);
});
</script></body></html>"""
good("web_timer", fence("html", TIMER))
bad("web_timer", fence("html", TIMER.replace("n--;", "n--")).replace("clearInterval(t);\n  t =", "clearInterval(t)\n  t = ((").replace("}, 1000);", "}, 1000);"), "syntax_html")

SUM_OK = "function sum(arr) {\n  let total = 0;\n  for (let i = 0; i < arr.length; i++) {\n    total += arr[i];\n  }\n  return total;\n}"
good("web_fix_js", fence("javascript", SUM_OK) + "\nПричины: цикл выходил за границу массива (<= вместо <).")
bad("web_fix_js", fence("javascript", SUM_OK.replace("i < arr.length", "i <= arr.length")) + "\nПричины: нет.", "run")      # not fixed
bad("web_fix_js", fence("javascript", SUM_OK), "reasons_line")
bad("web_fix_js", fence("javascript", SUM_OK.replace("return total;", "return total;;}}")) + "\nПричины: x.", "syntax_js")
bad("web_fix_js", fence("javascript", SUM_OK) + "\n" + fence("javascript", SUM_OK) + "\nПричины: x.", "one_block")

DEB = "function debounce(fn, delay) {\n  // таймер для отложенного вызова\n  let timer = null;\n  return function (...args) {\n    // сбрасываем прошлый таймер\n    clearTimeout(timer);\n    // запускаем новый\n    timer = setTimeout(() => fn.apply(this, args), delay);\n  };\n}\n\nconst input = document.querySelector('#search');\n// поиск после паузы 300 мс\ninput.addEventListener('input', debounce((e) => {\n  console.log('search:', e.target.value);\n}, 300));"
good("web_comment_js", fence("javascript", DEB))
bad("web_comment_js", fence("javascript", DEB.replace("clearTimeout(timer);", "clearTimeout(timer); timer = null;")), "same_code")
bad("web_comment_js", fence("javascript", DEB.replace("таймер для отложенного вызова", "timer").replace("сбрасываем прошлый таймер", "reset").replace("запускаем новый", "start").replace("поиск после паузы 300 мс", "search")), "comments_ru")

good("web_explain_js", "Функция debounce откладывает вызов fn: если её вызвали снова до истечения задержки, прошлый таймер сбрасывается. Так обработчик срабатывает один раз после паузы, например при вводе текста в поиске.")
bad("web_explain_js", "This function delays calling fn until the user stops triggering it. It uses a timer and clears it on every call so that only the last call runs after the delay.", "russian")
bad("web_explain_js", "Это debounce.", "russian")

good("web_chat_center", "Используй flex на родителе:\n```css\nbody { display: flex; justify-content: center; align-items: center; min-height: 100vh; }\n```")
good("web_chat_center", "```css\nbody {\n  display: grid;\n  place-items: center; /* центрируем по обеим осям */\n  min-height: 100vh;\n}\n```")
bad("web_chat_center", "Используй flex на родителе:\n```css\nbody { display: flex; justify-content: center; align-items: center;\n```", "syntax_css")
bad("web_chat_center", "Используй flex на родителе:\n```css\nbody { display: flex; justify-content: center; align-items: center;", "not_truncated")
bad("web_chat_center", "Use flexbox on the parent:\n```css\nbody { display: flex; justify-content: center; }\n```", "russian")
bad("web_chat_center", "Просто используй margin.", "has_code")

# ---------------- python ----------------
good("py_prime", fence("python", "def is_prime(n):\n    if n < 2:\n        return False\n    i = 2\n    while i * i <= n:\n        if n % i == 0:\n            return False\n        i += 1\n    return True\n\nif __name__ == '__main__':\n    print(is_prime(7))"))
bad("py_prime", fence("python", "def is_prime(n):\n    for i in range(2, n):\n        if n % i == 0:\n            return False\n    return True"), "run")   # is_prime(1) == True
bad("py_prime", fence("python", "def is_prime(n)\n    return n > 1"), "syntax_python")
bad("py_prime", fence("python", "def is_prime(n):\n    return input()"), "run")                                      # hangs/fails on stdin
bad("py_prime", fence("python", "import time\ndef is_prime(n):\n    while True:\n        pass"), "run")             # infinite loop: timeout

good("py_uniq", fence("python", "def uniq(items):\n    seen = set()\n    out = []\n    for x in items:\n        if x not in seen:\n            seen.add(x)\n            out.append(x)\n    return out"))
bad("py_uniq", fence("python", "def uniq(items):\n    return list(set(items))"), "run")                                # order lost (3,1,2 vs set order)

good("py_words", fence("python", "import re\nfrom collections import Counter\n\ndef count_words(text):\n    return dict(Counter(re.findall(r'\\w+', text.lower())))"))
bad("py_words", fence("python", "def count_words(text):\n    return {w: text.split().count(w) for w in text.split()}"), "run")

good("py_file", fence("python", "def count_lines(path):\n    with open(path, encoding='utf-8') as f:\n        return sum(1 for line in f if line.strip())"))
bad("py_file", fence("python", "def count_lines(path):\n    with open(path) as f:\n        return len(f.readlines())"), "run")

AVG = "def average(numbers):\n    total = 0\n    for n in numbers:\n        total += n\n    return total / len(numbers)"
good("py_fix_logic", fence("python", AVG) + "\nПричины: цикл начинался с индекса 1 и пропускал первый элемент.")
bad("py_fix_logic", fence("python", "def average(numbers):\n    total = 0\n    for i in range(1, len(numbers)):\n        total += numbers[i]\n    return total / len(numbers)") + "\nПричины: ничего.", "run")

RN = "def read_names(path):\n    names = []\n    with open(path, encoding=\"utf-8\") as f:\n        for line in f:\n            name = line.strip()\n            if name:\n                names.append(name)\n    return names"
good("py_fix_syntax", fence("python", RN) + "\nПричины: пропущено двоеточие; неверный отступ тела цикла.")
bad("py_fix_syntax", fence("python", RN.replace("as f:", "as f")) + "\nПричины: x.", "syntax_python")

TESTS = "import pytest\nfrom mymod import clamp\n\n\ndef test_inside():\n    assert clamp(5, 0, 10) == 5\n\n\ndef test_low():\n    assert clamp(-1, 0, 10) == 0\n\n\ndef test_high():\n    assert clamp(99, 0, 10) == 10\n\n\ndef test_bad_range():\n    with pytest.raises(ValueError):\n        clamp(1, 5, 0)"
good("py_tests", fence("python", TESTS))
bad("py_tests", fence("python", TESTS.replace("== 0\n", "== 5\n")), "run")                                           # wrong expectation
bad("py_tests", fence("python", "from mymod import clamp\n\ndef test_inside():\n    assert clamp(5, 0, 10) == 5"), "tests_min")

COM = "import re\n\n\ndef slugify(title):\n    # приводим к нижнему регистру\n    title = title.lower().strip()\n    # заменяем всё лишнее на дефис\n    title = re.sub(r'[^a-z0-9]+', '-', title)\n    # убираем дефисы по краям\n    return title.strip('-')\n\n\ndef make_urls(titles):\n    urls = []\n    for t in titles:\n        urls.append('/post/' + slugify(t))\n    return urls"
good("py_comment", fence("python", COM))
bad("py_comment", fence("python", COM.replace("'/post/'", "'/p/'")), "same_code")
bad("py_comment", fence("python", COM) + "\nЯ добавил комментарии к функциям slugify и make_urls, код остался прежним, как просили.", "no_prose")

OPT = "def has_duplicates(items):\n    return len(set(items)) != len(items)"
good("py_optimize", fence("python", OPT))
bad("py_optimize", fence("python", "def has_duplicates(items):\n    return len(set(items)) == len(items)"), "run")
bad("py_optimize", fence("python", "def has_dups(items):\n    return len(set(items)) != len(items)"), "must:def has_duplicates")

good("py_explain", "Функция group_by_len группирует слова по длине. Она проходит по списку, кладёт каждое слово в список по ключу len(w) и в конце возвращает обычный словарь.")
bad("py_explain", "The function groups words by their length using a defaultdict of lists and returns a normal dict at the end.", "russian")

good("py_chat_async", "Используй asyncio.gather:\n```python\nimport asyncio\n\nasync def a():\n    await asyncio.sleep(1)\n\nasync def b():\n    await asyncio.sleep(2)\n\nasync def main():\n    await asyncio.gather(a(), b())\n\nasyncio.run(main())\n```")
bad("py_chat_async", "Используй asyncio.gather:\n```python\nimport asyncio\nasync def main():\n    await asyncio.gather(a(), b()\n```", "syntax_python")

# ---------------- telegram ----------------
AIO = """import asyncio
import os

from aiogram import Bot, Dispatcher, F
from aiogram.filters import CommandStart
from aiogram.types import Message

dp = Dispatcher()


@dp.message(CommandStart())
async def start(message: Message):
    await message.answer(f"Привет, {message.from_user.full_name}!")


@dp.message(F.text)
async def echo(message: Message):
    await message.answer(message.text)


async def main():
    bot = Bot(token=os.environ["BOT_TOKEN"])
    await dp.start_polling(bot)


if __name__ == "__main__":
    asyncio.run(main())"""
good("tg_aiogram_start", fence("python", AIO))
bad("tg_aiogram_start", fence("python", AIO.replace('os.environ["BOT_TOKEN"]', '"123456789:AAH-abcdefghijklmnopqrstuvwxyz012345"')), "forbid:\\d{8,}:[A-Za-z0-9_-]{30,}")
bad("tg_aiogram_start", fence("python", "import os\nfrom aiogram import Bot, Dispatcher, types\nfrom aiogram.utils import executor\nbot = Bot(token=os.environ['T'])\ndp = Dispatcher(bot)\n@dp.message_handler(commands=['start'])\nasync def s(m: types.Message):\n    await m.answer('hi')\nexecutor.start_polling(dp)"), "forbid:executor\\.start_polling")

good("tg_aiogram_text", "Вот обработчик:\n```python\nfrom aiogram import F, Router\nfrom aiogram.types import Message\n\nrouter = Router()\n\n\n@router.message(F.text)\nasync def count(message: Message):\n    await message.answer(f\"Символов: {len(message.text)}\")\n```")

TB = "import os\nimport telebot\n\nbot = telebot.TeleBot(os.environ['BOT_TOKEN'])\n\n@bot.message_handler(commands=['start'])\ndef start(message):\n    bot.reply_to(message, 'Привет!')\n\n@bot.message_handler(commands=['help'])\ndef help_(message):\n    bot.reply_to(message, 'Справка')\n\n@bot.message_handler(func=lambda m: True)\ndef other(message):\n    bot.reply_to(message, 'Не понял, напиши /help')\n\nbot.infinity_polling()"
good("tg_telebot", fence("python", TB))
bad("tg_telebot", fence("python", TB.replace("os.environ['BOT_TOKEN']", "'TOKEN'")), "must:os\\.(environ|getenv)")

good("tg_fix_aiogram2", fence("python", AIO.replace("@dp.message(F.text)\nasync def echo(message: Message):\n    await message.answer(message.text)\n\n\n", "")) + "\nПричины: executor удалён в aiogram 3; хендлеры регистрируются через @dp.message; запуск через asyncio.run.")
bad("tg_fix_aiogram2", fence("python", "import os\nfrom aiogram import Bot, Dispatcher, types\nfrom aiogram.utils import executor\nbot = Bot(token=os.environ['T'])\ndp = Dispatcher(bot)\nexecutor.start_polling(dp)") + "\nПричины: x.", "forbid:executor")

TGC = AIO.replace("dp = Dispatcher()", "# диспетчер бота\ndp = Dispatcher()").replace("async def start", "# команда /start\nasync def start").replace("async def main", "# запуск бота\nasync def main")
good("tg_comment", fence("python", TGC))
bad("tg_comment", fence("python", TGC.replace("asyncio.run(main())", "asyncio.run(main(), debug=True)")), "same_code")

# ---------------- heroku / hikka ----------------
HKM = "from .. import loader, utils\n\n\n@loader.tds\nclass HelloMod(loader.Module):\n    strings = {\"name\": \"Hello\"}\n\n    @loader.command()\n    async def hello(self, message):\n        await utils.answer(message, \"Привет из модуля!\")"
good("hk_hello", fence("python", HKM))
bad("hk_hello", fence("python", HKM.replace("@loader.tds\n", "")), "must:@loader\\.tds")
bad("hk_hello", fence("python", "import telebot\nbot = telebot.TeleBot('x')"), "must:from \\.\\. import loader")

HKF = "from .. import loader, utils\n\n\n@loader.tds\nclass EchoMod(loader.Module):\n    strings = {\"name\": \"Echo\"}\n\n    @loader.command()\n    async def echo(self, message):\n        args = utils.get_args_raw(message)\n        await utils.answer(message, args or \"Нет текста\")"
good("hk_fix", fence("python", HKF) + "\nПричины: не было импорта loader и utils; не хватало декоратора @loader.tds.")
bad("hk_fix", fence("python", HKF.replace("from .. import loader, utils\n\n\n", "")) + "\nПричины: x.", "must:from \\.\\. import loader")

HKP = "from .. import loader, utils\nimport time\n\n\n@loader.tds\nclass PingMod(loader.Module):\n    strings = {\"name\": \"Ping\"}\n\n    @loader.command()\n    async def ping(self, message):\n        start = time.perf_counter()\n        await utils.answer(message, \"pong\")\n        ms = (time.perf_counter() - start) * 1000\n        await utils.answer(message, f\"pong {ms:.0f} мс\")"
good("hk_ping", "Вот модуль:\n" + fence("python", HKP))

# ---------------- FIM ----------------
good("fim_py_loop", "a, b = b, a + b")
good("fim_py_loop", "a, b = b, a + b<|endoftext|>garbage that must be cut", )
bad("fim_py_loop", "a, b = b, a + b\n    return a\n\ndef main():\n    print(fib(5))\n```\nThis code defines fib.", "fim_no_markup", hit_limit=True)
bad("fim_py_loop", "a = a + 1", "run")
bad("fim_py_loop", "a, b = b, a + b\n  oops(", "syntax_python")
bad("fim_py_loop", "", "answered")
bad("fim_py_loop", "<|endoftext|>", "fim_nonempty")

good("fim_py_init", "self.name = name\n        self.age = age")
bad("fim_py_init", "self.name = name", "run")
good("fim_js_reverse", "str.split('').reverse().join('')")
bad("fim_js_reverse", "str.split('').reverse().join(''))", "syntax_js")
good("fim_html_li", "<li>Три</li>")
bad("fim_html_li", "<li>Три</li></li>", "syntax_html")
good("fim_css_btn", "border: none;\n  padding: 8px 16px;")
bad("fim_css_btn", "border none", "syntax_css")
good("fim_tg_start", "await message.answer(\"Привет!\")")
bad("fim_tg_start", "print('hi')", "must:message\\.(answer|reply)\\(")
bad("fim_py_return", "n %% 2 == 0 and\n", "syntax_python")
good("fim_py_return", "n % 2 == 0")

# ---------------- games (pgame) ----------------
CATCH = """import pygame
from pgame import Game, Scene, Label, Joystick, Sprite, Group, YELLOW, GREEN

class Play(Scene):
    def on_enter(self):
        self.score = 0
        self.joy = self.add(Joystick())
        self.add(Label(lambda: "Счёт: %d" % self.score, (20, 40), 36, YELLOW, "midleft"))
        self.basket = Sprite(x=self.W / 2, y=self.H - 150, size=(100, 30), color=GREEN)
        self.coins = Group()
        self.every(0.8, self.spawn)
    def spawn(self):
        c = Sprite(x=self.W / 2, y=0, size=(30, 30), color=YELLOW, shape="circle")
        c.vy = 250
        self.coins.add(c)
    def update(self, dt):
        self.basket.x += self.joy.value[0] * 400 * dt
        self.coins.update(dt)
        for c in self.coins.collide(self.basket):
            c.kill()
            self.score += 1
    def draw(self, s):
        self.coins.draw(s)
        self.basket.draw(s)

Game("Ловец", size=(540, 960), mode="expand").run(Play())"""
good("game_catch", fence("python", CATCH))
bad("game_catch", fence("python", CATCH.replace("Group, YELLOW", "Group, Gamez, YELLOW")), "pgame_names")                   # name not in pgame.py
bad("game_catch", fence("python", CATCH.replace("self.coins.collide(self.basket)", "self.coins.nothing(self.basket)")), "run_pgame")  # crashes at runtime
bad("game_catch", fence("python", CATCH.replace("Joystick()", "Joystik()").replace("Joystick,", "Joystick,")), "run_pgame")
bad("game_catch", fence("python", CATCH.replace("import pygame", "import pygame\nimg = pygame.image.load('a.png')")), "forbid:" + TASKS["game_catch"]["checks"]["forbid"][1])
bad("game_catch", fence("python", CATCH.replace("from pgame import", "import pygame as pg2\nfrom pgameX import")), "run_pgame")
SAVE = "Рекорд хранит `record`:\n" + fence("python", "from pgame import record, data_get\nbest = data_get('best', 0)\nif record('best', 10):\n    best = 10") + "\nФайл .save.json лежит в папке проекта."
good("game_save", SAVE)
bad("game_save", SAVE.replace("record, data_get", "record, data_load"), "pgame_names")
PYG = "Вот простая игра:\n" + fence("python", "import pygame\npygame.init()\nscreen = pygame.display.set_mode((400, 300))\nrun = True\nwhile run:\n    for e in pygame.event.get():\n        if e.type == pygame.QUIT:\n            run = False\n    pygame.display.flip()\npygame.quit()") + "\nСтрелки двигают квадрат."
good("game_pygame", PYG)
bad("game_pygame", PYG.replace("pygame.QUIT", "pygame.EXIT"), "must:pygame\\.QUIT")


def main():
    failures = 0
    for i, (tid, text, kw, expect) in enumerate(CASES):
        resp = {"ok": True, "text": text, "hit_limit": False, "tokens": 50}
        resp.update(kw)
        r = score.score_task(TASKS[tid], resp)
        failed = [c["name"] for c in r["checks"] if not c["ok"]]
        if expect is None:
            okc = r["passed"]
            msg = "expected PASS, failed: %s" % [(c["name"], c["detail"]) for c in r["checks"] if not c["ok"]]
        else:
            okc = expect in failed
            msg = "expected FAIL on %r, got failed=%s" % (expect, failed)
        if not okc:
            failures += 1
            print("FAIL #%d %s: %s" % (i, tid, msg))
    print("%d cases, %d wrong" % (len(CASES), failures))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
