// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

/**
 * [asset] = путь в assets (например pygame/games/snake.py): тогда текст берётся оттуда (см. [Templates.text]), [body] нужен как запасной.
 * [gfx] = шаблон графики Pygame: показывается только в сборке с модулем :pygame (BuildConfig.PYGAME).
 */
data class Template(val title: String, val fileName: String, val body: String, val asset: String? = null, val gfx: Boolean = false)

object Templates {
    /** Шаблоны для диалога «Новый файл»: графические только если в сборке есть Pygame. */
    fun visible(): List<Template> = all.filter { !it.gfx || BuildConfig.PYGAME }

    /** Текст шаблона: из assets (игры pgame), при ошибке чтения запасной [Template.body]. */
    fun text(ctx: android.content.Context, t: Template): String {
        val a = t.asset ?: return t.body
        return try {
            ctx.assets.open(a).use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (_: Throwable) { t.body }
    }

    private const val Q3 = "\"\"\""
    private const val TOKEN_PY =
        "TOKEN = open(\"token.txt\").read().strip()  # положи токен бота в файл token.txt рядом\n"

    val all = listOf(
        Template("Бот: pyTelegramBotAPI", "bot_telebot.py", """
import telebot

$TOKEN_PY
bot = telebot.TeleBot(TOKEN)


@bot.message_handler(commands=["start"])
def start(message):
    bot.reply_to(message, "Привет! Бот работает на YfeeCode")


@bot.message_handler(func=lambda m: True)
def echo(message):
    bot.reply_to(message, message.text)


print("Бот запущен")
bot.infinity_polling()
""".trimStart()),
        Template("Бот: aiogram 2.x", "bot_aiogram.py", """
import logging
from aiogram import Bot, Dispatcher, executor, types

logging.basicConfig(level=logging.INFO)
$TOKEN_PY
bot = Bot(token=TOKEN)
dp = Dispatcher(bot)


@dp.message_handler(commands=["start"])
async def start(message: types.Message):
    await message.answer("Привет! Бот работает на YfeeCode")


@dp.message_handler()
async def echo(message: types.Message):
    await message.answer(message.text)


if __name__ == "__main__":
    executor.start_polling(dp, skip_updates=True)
""".trimStart()),
        Template("Бот: pyrogram", "bot_pyrogram.py", """
from pyrogram import Client, filters

API_ID = 0          # https://my.telegram.org
API_HASH = ""
$TOKEN_PY
app = Client("yfeecode_bot", api_id=API_ID, api_hash=API_HASH, bot_token=TOKEN, in_memory=True)


@app.on_message(filters.command("start"))
async def start(client, message):
    await message.reply("Привет! Бот работает на YfeeCode")


app.run()
""".trimStart()),
        Template("Модуль Heroku", "MyMod.py", """
# meta developer: @yfeeeee
from .. import loader, utils


@loader.tds
class MyMod(loader.Module):
    ${Q3}Описание модуля${Q3}

    strings = {"name": "MyMod", "hello": "Привет из модуля!"}

    @loader.command()
    async def hellocmd(self, message):
        ${Q3}Поздороваться${Q3}
        args = utils.get_args_raw(message)
        await utils.answer(message, self.strings("hello") + (" " + args if args else ""))
""".trimStart()),
        Template("Бот: aiogram 3 + .env", "bot_aiogram3.py", """
# developer: @yfeeeee
# Токен: в терминале выполни  env set BOT_TOKEN твой_токен
# Нужен aiogram 3: вкладка Linux, pip install aiogram, запуск: lpy bot_aiogram3.py
# (во встроенном Python стоит aiogram 2, там этот код не заработает)
import asyncio
import os

from aiogram import Bot, Dispatcher, types
from aiogram.filters import Command

bot = Bot(token=os.environ["BOT_TOKEN"])
dp = Dispatcher()


@dp.message(Command("start"))
async def start(message: types.Message):
    await message.answer("Привет! Бот работает.")


@dp.message()
async def echo(message: types.Message):
    await message.answer(message.text or "...")


async def main():
    await dp.start_polling(bot)


asyncio.run(main())
""".trimStart()),
        Template("Бот: Flask для Heroku (web)", "web_bot.py", """
# developer: @yfeeeee
# Procfile:  web: python3 web_bot.py   (yfee-heroku init)
import os

import telebot
from flask import Flask, request

bot = telebot.TeleBot(os.environ["BOT_TOKEN"])
app = Flask(__name__)


@bot.message_handler(commands=["start"])
def start(message):
    bot.reply_to(message, "Привет с Heroku!")


@app.route("/" + os.environ["BOT_TOKEN"], methods=["POST"])
def hook():
    bot.process_new_updates([telebot.types.Update.de_json(request.get_data().decode("utf-8"))])
    return "ok", 200


@app.route("/")
def index():
    url = os.environ.get("APP_URL", "")
    if url:
        bot.remove_webhook()
        bot.set_webhook(url=url + "/" + os.environ["BOT_TOKEN"])
    return "bot ok", 200


if __name__ == "__main__":
    app.run(host="0.0.0.0", port=int(os.environ.get("PORT", 5000)))
""".trimStart()),
        Template("Модуль Heroku: конфиг + watcher", "CfgMod.py", """
# meta developer: @yfeeeee
from .. import loader, utils


@loader.tds
class CfgMod(loader.Module):
    ${Q3}Модуль с настройкой и наблюдателем${Q3}

    strings = {"name": "CfgMod", "hit": "Нашёл слово!"}

    def __init__(self):
        self.config = loader.ModuleConfig(
            loader.ConfigValue("word", "привет", "Слово для поиска"),
        )

    @loader.command()
    async def wordcmd(self, message):
        ${Q3}Показать текущее слово${Q3}
        await utils.answer(message, self.config["word"])

    @loader.watcher(only_messages=True)
    async def watcher(self, message):
        if self.config["word"] in (getattr(message, "raw_text", "") or ""):
            await message.respond(self.strings("hit"))
""".trimStart()),
        Template("JS: бот на fetch", "bot.js", """
// Токен: впиши ниже. Работает через WebView (без Node).
const TOKEN = "PASTE_TOKEN_HERE";
const API = "https://api.telegram.org/bot" + TOKEN;
let offset = 0;

async function loop() {
  while (true) {
    try {
      const r = await fetch(API + "/getUpdates?timeout=25&offset=" + offset);
      const data = await r.json();
      for (const u of data.result || []) {
        offset = u.update_id + 1;
        if (u.message && u.message.text) {
          console.log("msg:", u.message.text);
          await fetch(API + "/sendMessage", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ chat_id: u.message.chat.id, text: u.message.text })
          });
        }
      }
    } catch (e) { console.error(e); await new Promise(r => setTimeout(r, 3000)); }
  }
}
loop();
""".trimStart()),
        Template("HTML-страница", "index.html", FileStoreTemplates.html),
        Template("C++: Hello", "main.cpp", FileStoreTemplates.cpp),
        Template("C#: Hello", "Program.cs", FileStoreTemplates.cs),
        Template("Игра Pygame: пустая (pgame)", "game.py", PgameTemplates.empty, gfx = true),
        Template("Игра Pygame: платформер", "platformer.py", PgameTemplates.fallback("platformer"), "pygame/games/platformer.py", true),
        Template("Игра Pygame: змейка", "snake.py", PgameTemplates.fallback("snake"), "pygame/games/snake.py", true),
        Template("Игра Pygame: Flappy", "flappy.py", PgameTemplates.fallback("flappy"), "pygame/games/flappy.py", true),
        Template("Игра Pygame: шутер", "shooter.py", PgameTemplates.fallback("shooter"), "pygame/games/shooter.py", true),
        Template("Игра Pygame: арканоид", "breakout.py", PgameTemplates.fallback("breakout"), "pygame/games/breakout.py", true),
        Template("Pygame: просто окно (чистый pygame)", "window.py", PgameTemplates.window, gfx = true)
    )
}

private object FileStoreTemplates {
    val html = "<!DOCTYPE html>\n<html>\n<head>\n    <meta charset=\"utf-8\">\n    <title>Page</title>\n</head>\n<body>\n    \n</body>\n</html>\n"
    val cpp = "#include <iostream>\n\nint main() {\n    std::cout << \"Hello\" << std::endl;\n    return 0;\n}\n"
    val cs = "using System;\n\nclass Program\n{\n    static void Main()\n    {\n        Console.WriteLine(\"Hello\");\n    }\n}\n"
}

private object PgameTemplates {
    /** Запасной текст, если игры нет в assets: маленькая заготовка с тем же именем. */
    fun fallback(name: String) = "# developer: @yfeeeee\n# Пример \"$name\" не найден в assets, взята пустая заготовка pgame.\n" + empty

    val empty = """
# developer: @yfeeeee
# Пустая игра на pgame (движок YfeeCode). Запуск: кнопка ▶. Касание двигает шарик.
from pgame import Game, Scene, Label, WHITE


class Main(Scene):
    bg = (20, 24, 40)

    def on_enter(self):
        self.x, self.y = 270, 480
        self.add(Label("Привет, pgame!", (270, 120), size=36))

    def on_touch(self, kind, t):
        self.x, self.y = t.x, t.y

    def update(self, dt):
        pass

    def draw(self, surf):
        import pygame
        pygame.draw.circle(surf, WHITE, (int(self.x), int(self.y)), 30)


Game("Моя игра", size=(540, 960)).run(Main())
""".trimStart()

    val window = """
# developer: @yfeeeee
# Чистый pygame без движка pgame: окно, цикл событий, рисование. Запуск: кнопка ▶.
import pygame

pygame.init()
screen = pygame.display.set_mode((480, 800))
clock = pygame.time.Clock()
x, y = 240, 400
running = True
while running:
    dt = clock.tick(60) / 1000
    for e in pygame.event.get():
        if e.type == pygame.QUIT:
            running = False
        elif e.type in (pygame.MOUSEBUTTONDOWN, pygame.MOUSEMOTION) and pygame.mouse.get_pressed()[0]:
            x, y = e.pos
    screen.fill((20, 24, 40))
    pygame.draw.circle(screen, (255, 255, 255), (x, y), 30)
    pygame.display.flip()
pygame.quit()
""".trimStart()
}
