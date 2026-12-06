# -*- coding: utf-8 -*-
# Source of tasks.json for the local quality evaluation of the AI assistant. Developer: @yfeeeee
# Edit here, then run:  python3 tools/ai/eval/tasks_src.py   (rewrites tasks.json)
#
# Task: id, cat (web|python|tgbot|heroku|edit|fim), kind (chat|edit|generate|fim), lang, input fields, checks.
#   chat:     prompt, optional file{name,lang,code}, optional history[[role,text]]
#   edit:     action (fix|optimize|comment|tests|explain), code, optional error
#   generate: prompt (description of the page / script)
#   fim:      prefix, suffix
# Checks (see score.py): syntax, must, must_any, forbid, must_text, format, russian, run, same_code, comments_ru, tests_min, prose_min
import json
import os

T = []


def task(id, cat, kind, lang, checks, **kw):
    d = {"id": id, "cat": cat, "kind": kind, "lang": lang}
    d.update(kw)
    d["checks"] = checks
    T.append(d)


NO_TOKEN = r"\d{8,}:[A-Za-z0-9_-]{30,}"
ENV_TOKEN = r"os\.(environ|getenv)"

# ============================== WEB ==============================
task("web_card", "web", "generate", "html",
     {"syntax": "html", "format": "code_only",
      "must": [r"<meta[^>]+viewport", r"<style", r"<h1", r"<a\s[^>]*href", r"<button|class=\"?btn"]},
     prompt="страница-визитка разработчика: имя, профессия, короткое описание, ссылки на GitHub и Telegram, кнопка «Написать мне»")

task("web_menu", "web", "generate", "html",
     {"syntax": "html", "format": "code_only",
      "must": [r"<nav|class=[\"'][^\"']*(menu|nav)", r"@media", r"<script", r"classList|style\.display", r"addEventListener|onclick"]},
     prompt="адаптивное меню сайта: на телефоне скрыто за кнопкой-бургером, по нажатию открывается и закрывается, на широком экране показывается в строку")

task("web_form", "web", "generate", "html",
     {"syntax": "html", "format": "code_only",
      "must": [r"<form", r"type=[\"']email[\"']", r"type=[\"']password[\"']", r"preventDefault", r"\.length", r"addEventListener\(\s*[\"']submit[\"']|onsubmit"]},
     prompt="форма регистрации: email, пароль (минимум 8 символов), повтор пароля; валидация на JavaScript с сообщениями об ошибках под полями, отправка блокируется при ошибках")

task("web_theme", "web", "generate", "html",
     {"syntax": "html", "format": "code_only",
      "must": [r"localStorage", r"<button|onclick|type=[\"']checkbox", r"classList|setAttribute|dataset", r"dark|тёмн|темн"]},
     prompt="переключатель светлой и тёмной темы: кнопка меняет тему, выбор сохраняется в localStorage и применяется при следующем открытии")

task("web_todo", "web", "generate", "html",
     {"syntax": "html", "format": "code_only",
      "must": [r"<input", r"<ul|<ol", r"createElement|innerHTML|insertAdjacentHTML", r"addEventListener|onclick", r"localStorage|JSON\."]},
     prompt="список дел: добавить задачу, отметить выполненной, удалить; список сохраняется в localStorage")

task("web_timer", "web", "generate", "html",
     {"syntax": "html", "format": "code_only",
      "must": [r"setInterval", r"clearInterval", r"<button", r"<script"]},
     prompt="таймер обратного отсчёта: поле для ввода секунд, кнопки «Старт», «Пауза» и «Сброс», крупные цифры, при нуле сообщение «Время вышло»")

task("web_flex", "web", "generate", "html",
     {"syntax": "html", "format": "code_only",
      "must": [r"display\s*:\s*flex", r"<header", r"<footer", r"<aside|sidebar", r"@media", r"min-height|100vh"]},
     prompt="раскладка на flexbox: шапка сверху, слева боковая колонка, справа контент, подвал прижат к низу; на телефоне колонка уходит под шапку")

task("web_fix_js", "web", "edit", "js",
     {"syntax": "js", "format": "fix", "must": [r"function sum"],
      "run": {"lang": "js", "append": "\nconst assert = require('assert');\nassert.strictEqual(sum([1, 2, 3]), 6);\nassert.strictEqual(sum([]), 0);\nassert.strictEqual(sum([5]), 5);\n"}},
     action="fix", error="sum([1, 2, 3]) возвращает NaN вместо 6",
     code="function sum(arr) {\n  let total = 0;\n  for (let i = 0; i <= arr.length; i++) {\n    total += arr[i];\n  }\n  return total;\n}\n")

task("web_fix_html", "web", "edit", "html",
     {"syntax": "html", "format": "fix", "must": [r"</head>", r"</html>", r"<img[^>]*\salt="]},
     action="fix",
     code="<!DOCTYPE html>\n<html>\n<head>\n  <title>Меню</title>\n<body>\n  <div class=\"menu\">\n    <ul>\n      <li><a href=\"/\">Главная</a>\n      <li><a href=\"/about\">О нас</a></li>\n    </ul>\n  <img src=\"logo.png\">\n</body>\n")

task("web_optimize_js", "web", "edit", "js",
     {"syntax": "js", "format": "code_only", "must": [r"getAdultNames"],
      "run": {"lang": "js", "append": "\nconst assert = require('assert');\nassert.deepStrictEqual(getAdultNames([{name: 'ann', age: 20}, {name: 'bob', age: 10}, {name: 'eva', age: 18}]), ['ANN', 'EVA']);\nassert.deepStrictEqual(getAdultNames([]), []);\n"}},
     action="optimize",
     code="function getAdultNames(users) {\n  const result = [];\n  for (let i = 0; i < users.length; i++) {\n    if (users[i].age >= 18) {\n      result.push(users[i].name.toUpperCase());\n    }\n  }\n  return result;\n}\n")

task("web_comment_js", "web", "edit", "js",
     {"syntax": "js", "format": "code_only", "same_code": True, "comments_ru": 3},
     action="comment",
     code="function debounce(fn, delay) {\n  let timer = null;\n  return function (...args) {\n    clearTimeout(timer);\n    timer = setTimeout(() => fn.apply(this, args), delay);\n  };\n}\n\nconst input = document.querySelector('#search');\ninput.addEventListener('input', debounce((e) => {\n  console.log('search:', e.target.value);\n}, 300));\n")

task("web_explain_js", "web", "edit", "js",
     {"format": "explain", "russian": True, "prose_min": 80, "must_text": [r"(?i)debounce|задерж|таймер|пауз"]},
     action="explain",
     code="function debounce(fn, delay) {\n  let timer = null;\n  return function (...args) {\n    clearTimeout(timer);\n    timer = setTimeout(() => fn.apply(this, args), delay);\n  };\n}\n")

task("web_chat_center", "web", "chat", "css",
     {"format": "chat", "russian": True, "prose_min": 15, "syntax": "css",
      "must": [r"justify-content|place-items|place-content|margin\s*:\s*auto|translate\(\s*-50%"]},
     prompt="Как отцентрировать div по вертикали и по горизонтали на странице? Дай короткий пример CSS.")

task("web_chat_fetch", "web", "chat", "js",
     {"format": "chat", "russian": True, "prose_min": 8, "syntax": "js",
      "must": [r"fetch\(", r"JSON\.stringify", r"Content-Type", r"catch|\.ok"]},
     prompt="Как в JavaScript отправить POST-запрос с JSON через fetch и обработать ошибку?")

# ============================== PYTHON ==============================
RUN_PY = lambda s: {"lang": "python", "append": "\n" + s + "\n"}

task("py_prime", "python", "generate", "python",
     {"syntax": "python", "format": "code_only", "must": [r"def is_prime"],
      "run": RUN_PY("assert is_prime(2) and is_prime(3) and is_prime(97)\nassert not is_prime(1) and not is_prime(0) and not is_prime(-7) and not is_prime(91)")},
     prompt="функция is_prime(n), которая проверяет, простое ли число; для n < 2 возвращает False")

task("py_uniq", "python", "generate", "python",
     {"syntax": "python", "format": "code_only", "must": [r"def uniq"],
      "run": RUN_PY("assert uniq([3, 1, 3, 2, 1]) == [3, 1, 2]\nassert uniq([]) == []\nassert uniq(['a', 'a']) == ['a']")},
     prompt="функция uniq(items), которая убирает дубли из списка и сохраняет порядок первых вхождений")

task("py_words", "python", "generate", "python",
     {"syntax": "python", "format": "code_only", "must": [r"def count_words"],
      "run": RUN_PY("assert dict(count_words('Привет, привет! Мир.')) == {'привет': 2, 'мир': 1}\nassert dict(count_words('')) == {}\nassert dict(count_words('A a b')) == {'a': 2, 'b': 1}")},
     prompt="функция count_words(text), которая считает частоту слов без учёта регистра и знаков препинания и возвращает словарь {слово: число}")

task("py_file", "python", "generate", "python",
     {"syntax": "python", "format": "code_only", "must": [r"def count_lines", r"open\("],
      "run": RUN_PY("import tempfile, os\np = os.path.join(tempfile.mkdtemp(), 'a.txt')\nwith open(p, 'w', encoding='utf-8') as f:\n    f.write('a\\n\\nb\\n  \\nc\\n')\nassert count_lines(p) == 3")},
     prompt="функция count_lines(path), которая открывает текстовый файл в UTF-8 и возвращает число непустых строк (строки из одних пробелов не считаются)")

task("py_fix_logic", "python", "edit", "python",
     {"syntax": "python", "format": "fix", "must": [r"def average"],
      "run": RUN_PY("assert average([2, 4, 6]) == 4\nassert average([10]) == 10")},
     action="fix",
     code="def average(numbers):\n    total = 0\n    for i in range(1, len(numbers)):\n        total += numbers[i]\n    return total / len(numbers)\n")

task("py_fix_syntax", "python", "edit", "python",
     {"syntax": "python", "format": "fix", "must": [r"def read_names"],
      "run": RUN_PY("import tempfile, os\np = os.path.join(tempfile.mkdtemp(), 'n.txt')\nwith open(p, 'w', encoding='utf-8') as f:\n    f.write('Аня\\n\\nБоб\\n')\nassert read_names(p) == ['Аня', 'Боб']")},
     action="fix", error="SyntaxError: expected ':'",
     code="def read_names(path):\n    names = []\n    with open(path, encoding=\"utf-8\") as f\n        for line in f:\n        name = line.strip()\n        if name:\n            names.append(name)\n    return names\n")

task("py_tests", "python", "edit", "python",
     {"syntax": "python", "format": "code_only", "tests_min": 3, "must": [r"assert"],
      "run": {"lang": "python", "prepend": "def clamp(x, lo, hi):\n    if lo > hi:\n        raise ValueError('lo > hi')\n    return max(lo, min(x, hi))\n",
              "strip_lines": r"^\s*from\s+\w+\s+import\s+.*clamp|^\s*import\s+(?!pytest|unittest)\w+\s*$",
              "append": "\nfor _n, _f in list(globals().items()):\n    if _n.startswith('test_') and callable(_f):\n        _f()\n"}},
     action="tests",
     code="def clamp(x, lo, hi):\n    if lo > hi:\n        raise ValueError('lo > hi')\n    return max(lo, min(x, hi))\n")

task("py_comment", "python", "edit", "python",
     {"syntax": "python", "format": "code_only", "same_code": True, "comments_ru": 3},
     action="comment",
     code="import re\n\n\ndef slugify(title):\n    title = title.lower().strip()\n    title = re.sub(r'[^a-z0-9]+', '-', title)\n    return title.strip('-')\n\n\ndef make_urls(titles):\n    urls = []\n    for t in titles:\n        urls.append('/post/' + slugify(t))\n    return urls\n")

task("py_optimize", "python", "edit", "python",
     {"syntax": "python", "format": "code_only", "must": [r"def has_duplicates", r"set\("],
      "run": RUN_PY("assert has_duplicates([1, 2, 1]) is True or has_duplicates([1, 2, 1]) == True\nassert not has_duplicates([1, 2, 3])\nassert not has_duplicates([])")},
     action="optimize",
     code="def has_duplicates(items):\n    for i in range(len(items)):\n        for j in range(len(items)):\n            if i != j and items[i] == items[j]:\n                return True\n    return False\n")

task("py_explain", "python", "edit", "python",
     {"format": "explain", "russian": True, "prose_min": 80},
     action="explain",
     code="from collections import defaultdict\n\n\ndef group_by_len(words):\n    groups = defaultdict(list)\n    for w in words:\n        groups[len(w)].append(w)\n    return dict(groups)\n")

task("py_chat_decorator", "python", "chat", "python",
     {"format": "chat", "russian": True, "prose_min": 30, "syntax": "python", "must": [r"def \w+\(", r"@\w+"]},
     prompt="Что такое декоратор в Python? Объясни коротко и дай пример, который замеряет время работы функции.")

task("py_chat_async", "python", "chat", "python",
     {"format": "chat", "russian": True, "prose_min": 8, "syntax": "python",
      "must": [r"asyncio\.gather|create_task|TaskGroup", r"asyncio\.run", r"async def"]},
     prompt="Как в Python запустить две async-функции одновременно и дождаться обеих?")

# ============================== TELEGRAM BOTS ==============================
task("tg_aiogram_start", "tgbot", "generate", "python",
     {"syntax": "python", "format": "code_only", "forbid": [NO_TOKEN, r"executor\.start_polling", r"message_handler", r"from aiogram\.utils import executor"],
      "must": [r"from aiogram import", r"Dispatcher", r"CommandStart|Command\(", r"asyncio\.run", r"start_polling", ENV_TOKEN, r"\.answer\("]},
     prompt="Telegram-бот на aiogram 3: команда /start приветствует по имени пользователя, а любое текстовое сообщение бот повторяет в ответ")

task("tg_aiogram_text", "tgbot", "chat", "python",
     {"format": "chat", "russian": True, "prose_min": 8, "syntax": "python", "forbid": [r"message_handler", r"executor"],
      "must": [r"F\.text|content_types|Message", r"router\.message|dp\.message", r"len\(", r"async def"]},
     prompt="Напиши обработчик текстовых сообщений для aiogram 3, который отвечает, сколько в сообщении символов.")

task("tg_telebot", "tgbot", "generate", "python",
     {"syntax": "python", "format": "code_only", "forbid": [NO_TOKEN],
      "must": [r"import telebot|from telebot import", r"TeleBot\(", r"@bot\.message_handler", r"commands=\[[\"']start[\"']", r"polling", ENV_TOKEN]},
     prompt="Telegram-бот на pyTelegramBotAPI (telebot): команды /start и /help с разными ответами, на остальной текст бот отвечает «Не понял, напиши /help»")

task("tg_inline", "tgbot", "generate", "python",
     {"syntax": "python", "format": "code_only", "forbid": [NO_TOKEN, r"message_handler", r"callback_query_handler", r"executor"],
      "must": [r"InlineKeyboardMarkup|InlineKeyboardBuilder", r"InlineKeyboardButton", r"callback_data", r"F\.data|CallbackQuery", r"\.answer\(", ENV_TOKEN, r"asyncio\.run"]},
     prompt="Telegram-бот на aiogram 3: по команде /menu показывает сообщение с двумя inline-кнопками «Да» и «Нет», по нажатию меняет текст сообщения на выбранный вариант")

task("tg_fsm", "tgbot", "generate", "python",
     {"syntax": "python", "format": "code_only", "forbid": [NO_TOKEN, r"message_handler", r"executor"],
      "must": [r"StatesGroup", r"State\(\)", r"FSMContext", r"set_state", r"update_data|get_data", r"state\.clear\(\)|state\.finish\(\)", ENV_TOKEN]},
     prompt="Telegram-бот на aiogram 3 с FSM: по команде /anketa спрашивает имя, затем возраст (только число), в конце выводит анкету и сбрасывает состояние")

task("tg_fix_aiogram2", "tgbot", "edit", "python",
     {"syntax": "python", "format": "fix", "forbid": [r"executor", r"message_handler", NO_TOKEN],
      "must": [r"Dispatcher", r"CommandStart|Command\(", r"start_polling", r"asyncio\.run"]},
     action="fix", error="ImportError: cannot import name 'executor' from 'aiogram.utils'",
     code="import os\nfrom aiogram import Bot, Dispatcher, types\nfrom aiogram.utils import executor\n\nbot = Bot(token=os.environ[\"BOT_TOKEN\"])\ndp = Dispatcher(bot)\n\n\n@dp.message_handler(commands=[\"start\"])\nasync def start(message: types.Message):\n    await message.reply(\"Привет!\")\n\n\nif __name__ == \"__main__\":\n    executor.start_polling(dp, skip_updates=True)\n")

task("tg_comment", "tgbot", "edit", "python",
     {"syntax": "python", "format": "code_only", "same_code": True, "comments_ru": 3},
     action="comment",
     code="import asyncio\nimport os\n\nfrom aiogram import Bot, Dispatcher, F\nfrom aiogram.filters import CommandStart\nfrom aiogram.types import Message\n\ndp = Dispatcher()\n\n\n@dp.message(CommandStart())\nasync def start(message: Message):\n    await message.answer(f\"Привет, {message.from_user.full_name}!\")\n\n\n@dp.message(F.text)\nasync def echo(message: Message):\n    await message.answer(message.text)\n\n\nasync def main():\n    bot = Bot(token=os.environ[\"BOT_TOKEN\"])\n    await dp.start_polling(bot)\n\n\nif __name__ == \"__main__\":\n    asyncio.run(main())\n")

# ============================== HEROKU / HIKKA ==============================
HK = [r"from \.\. import loader", r"@loader\.tds", r"class \w+\(loader\.Module\)", r"@loader\.command\(", r"utils\.answer", r"strings\s*=", r"async def \w+\(self, message"]

task("hk_hello", "heroku", "generate", "python",
     {"syntax": "python", "format": "code_only", "must": HK, "forbid": [NO_TOKEN]},
     prompt="модуль для Heroku/Hikka: команда .hello отвечает «Привет из модуля!»; у модуля есть имя в strings")

task("hk_ping", "heroku", "chat", "python",
     {"format": "chat", "russian": True, "prose_min": 8, "syntax": "python",
      "must": [r"from \.\. import loader", r"@loader\.tds", r"loader\.Module", r"@loader\.command\(", r"time", r"utils\.answer"]},
     prompt="Напиши модуль для Hikka: команда .ping отвечает «pong» и временем отклика в миллисекундах.")

task("hk_config", "heroku", "generate", "python",
     {"syntax": "python", "format": "code_only",
      "must": [r"from \.\. import loader", r"@loader\.tds", r"loader\.ModuleConfig", r"loader\.ConfigValue", r"self\.config\[", r"@loader\.command\("]},
     prompt="модуль для Heroku/Hikka с настройкой: в конфиге параметр greeting (строка, по умолчанию «Привет»), команда .greet отправляет это приветствие")

task("hk_fix", "heroku", "edit", "python",
     {"syntax": "python", "format": "fix",
      "must": [r"from \.\. import loader", r"@loader\.tds", r"class \w+\(loader\.Module\)", r"@loader\.command\(|async def \w+cmd", r"utils\.answer"]},
     action="fix", error="NameError: name 'loader' is not defined",
     code="class EchoMod(loader.Module):\n    strings = {\"name\": \"Echo\"}\n\n    async def echocmd(self, message):\n        \"\"\"<текст> — повторить текст\"\"\"\n        args = utils.get_args_raw(message)\n        await utils.answer(message, args or \"Нет текста\")\n")

task("hk_explain", "heroku", "edit", "python",
     {"format": "explain", "russian": True, "prose_min": 80},
     action="explain",
     code="from .. import loader, utils\n\n\n@loader.tds\nclass CounterMod(loader.Module):\n    strings = {\"name\": \"Counter\"}\n\n    def __init__(self):\n        self.count = 0\n\n    @loader.command()\n    async def count(self, message):\n        self.count += 1\n        await utils.answer(message, f\"Счёт: {self.count}\")\n")

task("hk_comment", "heroku", "edit", "python",
     {"syntax": "python", "format": "code_only", "same_code": True, "comments_ru": 3},
     action="comment",
     code="from .. import loader, utils\n\n\n@loader.tds\nclass RepeatMod(loader.Module):\n    strings = {\"name\": \"Repeat\"}\n\n    @loader.command()\n    async def rep(self, message):\n        args = utils.get_args_raw(message)\n        if not args:\n            await utils.answer(message, \"Нет текста\")\n            return\n        await utils.answer(message, args * 3)\n")

# ============================== GAMES (pgame / pygame) ==============================
PG_IMPORT = r"from pgame import|import pgame"
PG_FORBID = [r"surfarray|sndarray|freetype", r"pygame\.image\.load|load_image\(\s*[\"']", r"pygame\.mixer\.Sound\(\s*[\"']", r"^\s*import (requests|numpy)"]
PG = {"syntax": "python", "format": "code_only", "pgame": True, "run_pgame": True, "forbid": PG_FORBID}


def pg(**extra):
    d = dict(PG)
    for k, v in extra.items():
        d[k] = v
    return d


task("game_catch", "game", "generate", "python",
     pg(must=[PG_IMPORT, r"class \w+\(Scene\)", r"def update\(self, dt\)", r"def draw\(self, \w+\)", r"Joystick", r"\.run\(", r"[Ss]core|счёт|Счёт"]),
     prompt="игра: сверху падают монеты, игрок двигает корзину джойстиком и ловит их, вверху счёт")

task("game_snake", "game", "generate", "python",
     pg(must=[PG_IMPORT, r"class \w+\(Scene\)", r"on_swipe", r"def update\(self, dt\)", r"record\(|data_set\(|data_get\(", r"\.run\("]),
     prompt="игра змейка: управление свайпами, еда растит змейку, рекорд сохраняется")

task("game_flappy", "game", "generate", "python",
     pg(must=[PG_IMPORT, r"class \w+\(Scene\)", r"on_tap|on_touch", r"gravity|vy|grav", r"def update\(self, dt\)", r"\.run\("]),
     prompt="игра flappy: птица падает, тап подбрасывает вверх, между трубами нужно пролетать, счёт растёт")

task("game_platformer", "game", "generate", "python",
     pg(must=[PG_IMPORT, r"TileMap\(", r"Body\(", r"Camera\(", r"Joystick|DPad", r"TouchButton", r"\.jump\(", r"\.run\("]),
     prompt="платформер: уровень из строк TileMap, герой Body бегает джойстиком и прыгает кнопкой, камера следует за героем")

task("game_shooter", "game", "generate", "python",
     pg(must=[PG_IMPORT, r"class \w+\(Scene\)", r"Group\(", r"Sprite\(", r"on_touch|Joystick", r"def update\(self, dt\)", r"\.run\("]),
     prompt="шутер: корабль следует за пальцем, сам стреляет, сверху летят враги, при попадании враг исчезает, счёт растёт")

task("game_menu", "game", "generate", "python",
     pg(must=[PG_IMPORT, r"Button\(", r"(?s)class \w+\(Scene\).*class \w+\(Scene\)", r"\.(replace|push)\(", r"\.run\("]),
     prompt="игра с меню: стартовая сцена с кнопкой «Играть», по нажатию открывается игровая сцена, где тап по экрану увеличивает счёт")

task("game_pygame", "game", "chat", "python",
     {"format": "chat", "russian": True, "prose_min": 8, "syntax": "python", "forbid": [r"pygame\.image\.load|surfarray"],
      "must": [r"import pygame", r"pygame\.init\(\)|pygame\.display\.set_mode", r"pygame\.QUIT", r"while ", r"pygame\.display\.(flip|update)\(\)"]},
     prompt="Напиши на чистом pygame простую игру: квадрат двигается стрелками, нужно собирать круги, счёт в углу.")

task("game_save", "game", "chat", "python",
     {"format": "chat", "russian": True, "prose_min": 8, "syntax": "python", "pgame": True,
      "must": [PG_IMPORT, r"record\(|data_set\(", r"data_get\(|load_data\("]},
     prompt="Как в игре на pgame сохранять и показывать рекорд, чтобы он не пропадал после перезапуска? Покажи пример.")

# ============================== FIM (Допиши) ==============================
task("fim_py_loop", "fim", "fim", "python",
     {"fim": True, "syntax": "python", "must": [r"a, b = b, a \+ b|a, b = b, b \+ a|tmp|temp|c = a \+ b"],
      "run": RUN_PY("assert fib(10) == 55\nassert fib(1) == 1\nassert fib(0) == 0")},
     prefix="def fib(n):\n    a, b = 0, 1\n    for _ in range(n):\n        ", suffix="\n    return a\n")

task("fim_py_init", "fim", "fim", "python",
     {"fim": True, "syntax": "python", "must": [r"self\.name\s*=\s*name", r"self\.age\s*=\s*age"],
      "run": RUN_PY("u = User('Аня', 30)\nassert str(u) == 'Аня (30)'")},
     prefix="class User:\n    def __init__(self, name, age):\n        ", suffix="\n\n    def __str__(self):\n        return f\"{self.name} ({self.age})\"\n")

task("fim_py_return", "fim", "fim", "python",
     {"fim": True, "syntax": "python", "run": RUN_PY("assert is_even(4) is True\nassert is_even(7) is False")},
     prefix="def is_even(n):\n    \"\"\"Вернуть True, если n чётное.\"\"\"\n    return ", suffix="\n")

task("fim_js_reverse", "fim", "fim", "js",
     {"fim": True, "syntax": "js", "must": [r"split|reverse|for|\[\.\.\."],
      "run": {"lang": "js", "append": "\nrequire('assert').strictEqual(reverse('abc'), 'cba');\n"}},
     prefix="function reverse(str) {\n  return ", suffix=";\n}\n")

task("fim_js_handler", "fim", "fim", "js",
     {"fim": True, "syntax": "js", "must": [r"classList|style|textContent|innerHTML"]},
     prefix="const btn = document.querySelector('#toggle');\nconst box = document.querySelector('#box');\nbtn.addEventListener('click', () => {\n  ", suffix="\n});\n")

task("fim_html_li", "fim", "fim", "html",
     {"fim": True, "syntax": "html", "must": [r"<li>"]},
     prefix="<!DOCTYPE html>\n<html>\n<body>\n<ul>\n  <li>Один</li>\n  <li>Два</li>\n  ", suffix="\n</ul>\n</body>\n</html>\n")

task("fim_css_btn", "fim", "fim", "css",
     {"fim": True, "syntax": "css", "must": [r"[a-z-]+\s*:\s*[^;{}]+;"]},
     prefix=".btn {\n  background: #4caf50;\n  color: white;\n  ", suffix="\n}\n")

task("fim_tg_start", "fim", "fim", "python",
     {"fim": True, "syntax": "python", "must": [r"message\.(answer|reply)\("]},
     prefix="from aiogram import Router\nfrom aiogram.filters import CommandStart\nfrom aiogram.types import Message\n\nrouter = Router()\n\n\n@router.message(CommandStart())\nasync def start(message: Message):\n    ",
     suffix="\n")

if __name__ == "__main__":
    ids = [t["id"] for t in T]
    assert len(ids) == len(set(ids)), "duplicate ids"
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "tasks.json")
    with open(out, "w", encoding="utf-8") as f:
        json.dump(T, f, ensure_ascii=False, indent=1)
        f.write("\n")
    print(len(T), "tasks ->", out)
