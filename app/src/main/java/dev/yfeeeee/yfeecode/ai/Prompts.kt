// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import dev.yfeeeee.yfeecode.Lang

/** Параметры генерации (чистый Kotlin; в LlamaBridge.GenParams их переводит AiEngine). */
data class GenSpec(
    val maxTokens: Int,
    val temperature: Float,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val repeatPenalty: Float = 1.05f
)

/** Промпты и шаблоны задач для локальной модели Qwen2.5-Coder. Чистый Kotlin, без Android. */
object Prompts {
    /** Роль и текст: ("system" | "user" | "assistant") to текст. */
    private fun sys(t: String) = "system" to t
    private fun usr(t: String) = "user" to t

    /** Базовая часть системного промпта (около 200 токенов). Каркасы по теме добавляет [systemFor]. */
    private const val SYSTEM_HEAD = """Ты — ИИ-помощник по программированию внутри мобильного редактора кода YfeeCode (автор: @yfeeeee).
Специализация: HTML, CSS, JavaScript, Python, Telegram-боты (aiogram 3, pyTelegramBotAPI) и модули для Heroku/Hikka.
Правила:
- Отвечай по-русски, коротко и по делу, без воды и извинений."""
    private const val PROSE_RULE = "\n- После кода дай одно-два предложения пояснения по-русски."
    private const val SYSTEM_TAIL = """
- Код всегда в блоках с языком: ```python, ```html, ```javascript.
- Пиши полный, сразу запускаемый код с нужными import. Не обрывай код на середине.
- Не выдумывай функции и API. Если не уверен, скажи об этом одной фразой.
- Если в коде нужен токен бота или ключ, бери его из os.environ, не пиши в код."""

    private const val Q3 = "\"\"\""

    /** Каркас aiogram 3: подмешивается только к запросам про Telegram-ботов. */
    private const val SCAFFOLD_AIOGRAM = """
Эталон aiogram 3. Это aiogram 2, НЕ использовать: Dispatcher(bot), @dp.message_handler, executor, from aiogram.utils import executor.
```python
import asyncio, os
from aiogram import Bot, Dispatcher, F, Router
from aiogram.filters import Command, CommandStart
from aiogram.fsm.context import FSMContext
from aiogram.fsm.state import State, StatesGroup
from aiogram.types import CallbackQuery, InlineKeyboardButton, InlineKeyboardMarkup, Message

router = Router()

class Form(StatesGroup):
    name = State()

@router.message(CommandStart())
async def start(message: Message, state: FSMContext):
    await message.answer(f"Привет, {message.from_user.full_name}!")
    await state.set_state(Form.name)

@router.message(Form.name, F.text)
async def got_name(message: Message, state: FSMContext):
    await state.update_data(name=message.text)
    data = await state.get_data()
    await state.clear()

@router.message(Command("menu"))
async def menu(message: Message):
    kb = InlineKeyboardMarkup(inline_keyboard=[[InlineKeyboardButton(text="Да", callback_data="yes")]])
    await message.answer("Выбери", reply_markup=kb)

@router.callback_query(F.data == "yes")
async def on_yes(call: CallbackQuery):
    await call.message.edit_text("Да")
    await call.answer()

async def main():
    bot = Bot(token=os.environ["BOT_TOKEN"])  # токен бота только из окружения
    dp = Dispatcher()
    dp.include_router(router)
    await dp.start_polling(bot)

if __name__ == "__main__":
    asyncio.run(main())
```"""

    /** Укороченный каркас aiogram 3 для малого окна (около 250 токенов). */
    private const val SCAFFOLD_AIOGRAM_SHORT = """
Эталон aiogram 3 (aiogram 2 НЕ использовать: Dispatcher(bot), @dp.message_handler, executor):
```python
import asyncio, os
from aiogram import Bot, Dispatcher, F, Router
from aiogram.filters import CommandStart
from aiogram.types import CallbackQuery, Message

router = Router()

@router.message(CommandStart())
async def start(message: Message):
    await message.answer("Привет!")

@router.callback_query(F.data == "yes")
async def on_yes(call: CallbackQuery):
    await call.answer()

async def main():
    bot = Bot(token=os.environ["BOT_TOKEN"])
    dp = Dispatcher()
    dp.include_router(router)
    await dp.start_polling(bot)

asyncio.run(main())
```"""

    /** Каркас pyTelegramBotAPI. */
    private const val SCAFFOLD_TELEBOT = """
Эталон pyTelegramBotAPI:
```python
import os
import telebot
bot = telebot.TeleBot(os.environ["BOT_TOKEN"])  # токен бота только из окружения

@bot.message_handler(commands=["start"])
def start(message):
    bot.reply_to(message, "Привет!")

bot.infinity_polling()
```"""

    /** Каркас модуля Hikka/Heroku. */
    private const val SCAFFOLD_HIKKA = """
Эталон модуля Hikka/Heroku (имя команды = имя метода, первая строка docstring = описание):
```python
from .. import loader, utils

@loader.tds
class HelloMod(loader.Module):
    ${Q3}Описание модуля${Q3}
    strings = {"name": "Hello"}

    def __init__(self):
        self.config = loader.ModuleConfig(
            loader.ConfigValue("greeting", "Привет", "Приветствие", validator=loader.validators.String()),
        )

    @loader.command()
    async def hello(self, message):
        ${Q3}<текст> — описание команды${Q3}
        args = utils.get_args_raw(message)
        await utils.answer(message, self.config["greeting"])
```
Только так: файл начинается с from .. import loader, utils, перед классом всегда @loader.tds, без aiogram и message.edit, ответ через utils.answer."""

    /** Укороченный каркас модуля Hikka/Heroku для малого окна. */
    private const val SCAFFOLD_HIKKA_SHORT = """
Эталон модуля Hikka/Heroku:
```python
from .. import loader, utils

@loader.tds
class HelloMod(loader.Module):
    ${Q3}Описание${Q3}
    strings = {"name": "Hello"}

    @loader.command()
    async def hello(self, message):
        ${Q3}<текст> — описание команды${Q3}
        await utils.answer(message, utils.get_args_raw(message))
```
Только так: from .. import loader, utils, перед классом @loader.tds, ответ через utils.answer."""

    /** Каркас игры на pgame (движок YfeeCode поверх pygame): подмешивается к запросам про игры. */
    private const val SCAFFOLD_GAME = """
Эталон игры на pgame (всё в одном файле, касания, без внешних картинок: рисуй кодом через pixel_art и Sprite(color=, shape=)):
```python
import pygame
from pgame import Game, Scene, Label, Joystick, TouchButton, Sprite, Group, TileMap, Body, Camera, pixel_art, sfx, GREEN, RED, YELLOW

class Play(Scene):
    bg = (20, 24, 36)
    def on_enter(self):
        self.score = 0
        self.joy = self.add(Joystick())
        self.btn = self.add(TouchButton("A", (0, 0), 56, GREEN, layout=lambda g: (g.W - 90, g.H - 110)))
        self.add(Label(lambda: "Счёт: %d" % self.score, (20, 40), 36, YELLOW, "midleft"))
        self.hero = Sprite(pixel_art([".rr.", "rrrr", ".rr."], {"r": RED}, 8), self.W / 2, self.H / 2)
        self.items = Group()
        self.every(1.0, self.spawn)
    def spawn(self):
        c = Sprite(x=self.W / 2, y=0, size=(30, 30), color=YELLOW, shape="circle")
        c.vy = 200
        self.items.add(c)
    def update(self, dt):
        self.hero.x += self.joy.value[0] * 300 * dt
        self.items.update(dt)
        for c in self.items.collide(self.hero):
            c.kill()
            self.score += 1
            sfx("coin")
    def draw(self, s):
        self.items.draw(s)
        self.hero.draw(s)

Game("Моя игра", size=(540, 960), mode="expand").run(Play())
```
Только так: from pgame import ..., Scene с on_enter/update/draw, ввод Joystick, TouchButton, on_tap(x, y), on_swipe(direction, t). Карта: TileMap(rows, tile=48), Body(x, y, w, h).jump(), Camera(self.W, self.H); меню: game.replace(Scene), Button(text, rect, on_click). Рекорд: record("best", score). Не импортируй то, чего нет в pgame и pygame."""

    /** Укороченный каркас игры на pgame для малого окна. */
    private const val SCAFFOLD_GAME_SHORT = """
Эталон игры на pgame (один файл, касания, картинки рисуй кодом):
```python
from pgame import Game, Scene, Label, Joystick, Sprite, Group, pixel_art, YELLOW, RED

class Play(Scene):
    def on_enter(self):
        self.score = 0
        self.joy = self.add(Joystick())
        self.add(Label(lambda: "Счёт: %d" % self.score, (20, 40), 36, YELLOW, "midleft"))
        self.hero = Sprite(pixel_art([".rr.", "rrrr", ".rr."], {"r": RED}, 8), self.W / 2, self.H / 2)
    def update(self, dt):
        self.hero.x += self.joy.value[0] * 300 * dt
    def on_tap(self, x, y):
        self.score += 1
    def draw(self, s):
        self.hero.draw(s)

Game("Моя игра", size=(540, 960), mode="expand").run(Play())
```
Только pgame: Scene с on_enter/update/draw, Joystick, on_tap, Sprite, pixel_art. Не импортируй лишнего."""

    private val RE_HIKKA = Regex("hikka|heroku|хикка|хероку|loader\\.|юзербот", RegexOption.IGNORE_CASE)
    private val RE_TELEBOT = Regex("telebot|pytelegrambotapi", RegexOption.IGNORE_CASE)
    /** Каркас обычного pygame (без pgame): когда просят «чистый pygame». */
    private const val SCAFFOLD_PYGAME_PLAIN = """
Эталон игры на обычном pygame (один файл, картинки рисуй кодом, управление касанием/мышью и стрелками):
```python
import pygame
pygame.init()
screen = pygame.display.set_mode((480, 800))
clock = pygame.time.Clock()
x, y, score = 240, 400, 0
running = True
while running:
    dt = clock.tick(60) / 1000
    for e in pygame.event.get():
        if e.type == pygame.QUIT:
            running = False
        elif e.type == pygame.MOUSEBUTTONDOWN:
            x, y = e.pos
    keys = pygame.key.get_pressed()
    x += (keys[pygame.K_RIGHT] - keys[pygame.K_LEFT]) * 300 * dt
    screen.fill((20, 24, 36))
    pygame.draw.circle(screen, (255, 200, 0), (int(x), int(y)), 20)
    pygame.display.flip()
pygame.quit()
```
Только так: pygame.init(), цикл while с clock.tick, pygame.event.get() с pygame.QUIT, рисование и pygame.display.flip()."""

    /** Просьба про обычный pygame, без pgame. */
    private val RE_PLAIN = Regex("(чист|обычн|голы)\\p{L}* pygame|pure pygame|без pgame|не pgame|plain pygame", RegexOption.IGNORE_CASE)
    /** Явное упоминание движка: побеждает даже «бот». */
    private val RE_PGAME = Regex("pgame|pygame|пигейм|пайгейм", RegexOption.IGNORE_CASE)
    /** Игра по теме запроса; «игра в Telegram-боте» остаётся задачей aiogram. */
    private val RE_GAME = Regex("pgame|pygame|пигейм|пайгейм|(?<![\\p{L}])игр(у|а|ы|ой|е|ов)(?![\\p{L}])|(?<![\\p{L}])game(?![\\p{L}])|платформер|змейк|flappy|флэппи|шутер|тетрис|арканоид|джойстик|сенсорн\\p{L}* управлен|спрайт|тайлмап|tilemap|аркад", RegexOption.IGNORE_CASE)
    private val RE_AIOGRAM = Regex("aiogram|аиограм|telegram|телеграм|(?<![\\p{L}])бот|(?<![\\p{L}])bot(?![\\p{L}])", RegexOption.IGNORE_CASE)

    /**
     * Системный промпт под запрос: база плюс каркас только по теме (aiogram 3, pyTelegramBotAPI, модуль Hikka/Heroku).
     * [userText] — запрос и/или код, по ним ищутся ключевые слова. [prose] = false для задач «только код».
     * [maxTokens]: сколько токенов можно отдать под system целиком; полный каркас не влезает, берётся укороченный,
     * а если и он не влезает, остаётся только база. [force] = true: каркас подмешивается и для HTML/JS/CSS (чат про бота при открытом веб-файле).
     */
    fun systemFor(userText: String, lang: Lang = Lang.TEXT, prose: Boolean = true, maxTokens: Int = Int.MAX_VALUE, force: Boolean = false): String {
        val base = (SYSTEM_HEAD + (if (prose) PROSE_RULE else "") + SYSTEM_TAIL).trim()
        if (!force && lang != Lang.PYTHON && lang != Lang.TEXT) return base
        val t = userText.take(6000)
        val variants = when {
            RE_HIKKA.containsMatchIn(t) -> listOf(SCAFFOLD_HIKKA, SCAFFOLD_HIKKA_SHORT)
            RE_PLAIN.containsMatchIn(t) -> listOf(SCAFFOLD_PYGAME_PLAIN)
            RE_PGAME.containsMatchIn(t) || (RE_GAME.containsMatchIn(t) && !RE_TELEBOT.containsMatchIn(t) && !RE_AIOGRAM.containsMatchIn(t)) -> listOf(SCAFFOLD_GAME, SCAFFOLD_GAME_SHORT)
            RE_TELEBOT.containsMatchIn(t) -> listOf(SCAFFOLD_TELEBOT)
            RE_AIOGRAM.containsMatchIn(t) -> listOf(SCAFFOLD_AIOGRAM, SCAFFOLD_AIOGRAM_SHORT)
            else -> return base
        }
        for (v in variants) {
            val full = base + "\n" + v
            if (AiLogic.estimateTokens(full) <= maxTokens) return full
        }
        return base
    }

    /** Токены, которые в чате резервируются под историю и вопрос, когда решается, влезает ли каркас. */
    private const val CHAT_RESERVE_TOKENS = 400

    /** System для чата без файла: каркас по теме вопроса (в том числе при открытом веб-файле), если влезает в окно. */
    fun chatSystem(userText: String, lang: Lang, nCtx: Int = 4096): String =
        systemFor(userText, lang, true, nCtx - forCtx(CHAT, nCtx).maxTokens - 64 - CHAT_RESERVE_TOKENS, force = true)

    /** System + user для задачи: каркас подбирается по месту, которое осталось в окне после user-сообщения. */
    private fun build(userText: String, lang: Lang, prose: Boolean, user: String, spec: GenSpec, nCtx: Int): List<Pair<String, String>> {
        val room = nCtx - forCtx(spec, nCtx).maxTokens - 64 - AiLogic.estimateTokens(user) - 8
        return listOf(sys(systemFor(userText, lang, prose, room)), usr(user))
    }

    /** Правила для задач «правки»: только код. Живёт только здесь, в общий SYSTEM не входит. */
    private const val CODE_ONLY =
        "Выведи ТОЛЬКО один блок кода с полным результатом. Без пояснений до и после блока."

    /** Для тестов: результат дописывается в конец файла, поэтому исходный код повторять нельзя. */
    private const val TESTS_ONLY =
        "Выведи только код тестов, исходный код не повторяй: тесты будут добавлены в конец этого файла. Один блок кода, без пояснений."

    val CHAT: GenSpec = GenSpec(maxTokens = 640, temperature = 0.3f)
    val EDIT: GenSpec = GenSpec(maxTokens = 1024, temperature = 0.1f, topP = 0.85f, topK = 30, repeatPenalty = 1.03f)
    val EXPLAIN: GenSpec = GenSpec(maxTokens = 700, temperature = 0.2f)
    val PAGE: GenSpec = GenSpec(maxTokens = 1400, temperature = 0.25f, repeatPenalty = 1.03f)
    /**
     * Спецификация с учётом окна: при окне 2048 генерации страницы нужен больший бюджет на промпт, ответ короче;
     * при большом окне (6144, модель 7B) ответы длиннее: чат 900, правки 1536, страница 2000 токенов (температуры не меняются).
     */
    fun forCtx(spec: GenSpec, nCtx: Int): GenSpec = when {
        spec == PAGE && nCtx <= SMALL_CTX -> spec.copy(maxTokens = PAGE_SMALL_CTX_TOKENS)
        nCtx >= LARGE_CTX && spec == PAGE -> spec.copy(maxTokens = PAGE_LARGE_CTX_TOKENS)
        nCtx >= LARGE_CTX && spec == EDIT -> spec.copy(maxTokens = EDIT_LARGE_CTX_TOKENS)
        nCtx >= LARGE_CTX && spec == CHAT -> spec.copy(maxTokens = CHAT_LARGE_CTX_TOKENS)
        else -> spec
    }
    const val PAGE_SMALL_CTX_TOKENS = 1100
    const val LARGE_CTX = 6144
    const val PAGE_LARGE_CTX_TOKENS = 2000
    const val EDIT_LARGE_CTX_TOKENS = 1536
    const val CHAT_LARGE_CTX_TOKENS = 900

    val FIM: GenSpec = GenSpec(maxTokens = 128, temperature = 0.15f, topP = 0.9f, topK = 20, repeatPenalty = 1.0f)

    /** FIM малой модели (окно 2048, 0.5B): без стопов она дописывает функции и пояснения, поэтому вставка короткая. */
    val FIM_SMALL: GenSpec = FIM.copy(maxTokens = 48)
    const val SMALL_CTX = 2048
    fun fimSpec(nCtx: Int): GenSpec = if (nCtx <= SMALL_CTX) FIM_SMALL else FIM
    /** Нативные стопы FIM. Ограждение ``` сюда не входит: ответ может начинаться с ```python, его обрабатывает AiLogic.cleanFim. */
    @Suppress("UNUSED_PARAMETER")
    fun fimStops(nCtx: Int): List<String> = FIM_STOPS
    /** Малая модель: вставка обрывается на закрывающем ограждении и на пустой строке (их ищет AiLogic.cleanFim после ведущих переводов строки, а не нативный стоп). */
    fun fimBlankStop(nCtx: Int): Boolean = nCtx <= SMALL_CTX

    const val FIM_MAX_PREFIX = 1500
    const val FIM_MAX_SUFFIX = 500
    /** Максимум символов кода, которые кладём в один запрос на правку/объяснение. */
    const val MAX_CODE_CHARS = 5000
    /** Правки целиком (замена выделения или файла) разрешены только для кода короче этого: ответ должен уместиться в лимит токенов. */
    const val EDIT_MAX_CHARS = 3500
    /** То же при большом окне: ответ до 1536 токенов вмещает около 5000 символов кода. */
    const val EDIT_MAX_CHARS_LARGE = 5000
    /** Токены на system, инструкции и служебные токены шаблона (запас при расчёте размера кода под окно контекста). */
    const val PROMPT_OVERHEAD_TOKENS = 450

    /** Сколько символов кода влезает в запрос при окне [nCtx] и ответе до spec.maxTokens (код считаем по 3 символа на токен). */
    fun codeCharsFor(nCtx: Int, spec: GenSpec = EDIT): Int =
        ((nCtx - forCtx(spec, nCtx).maxTokens - 64 - PROMPT_OVERHEAD_TOKENS) * 3 * CODE_CHARS_PERCENT / 100).coerceAtLeast(300)

    /** Запас около 15%: кириллица и символы кода дороже 3 символов на токен, строгая проверка fits в AiEngine не должна срабатывать после прохождения лимита. */
    const val CODE_CHARS_PERCENT = 85

    /** Лимит кода для правки целиком: около 1500 символов при окне 2048 и 3500 при 4096. */
    fun editMaxChars(nCtx: Int): Int = minOf(if (nCtx >= LARGE_CTX) EDIT_MAX_CHARS_LARGE else EDIT_MAX_CHARS, codeCharsFor(nCtx, EDIT))

    /** Лимит кода для тестов: ответ отдельный, ограничивает только размер запроса. */
    fun testsMaxChars(nCtx: Int): Int = minOf(MAX_CODE_CHARS, codeCharsFor(nCtx, EDIT))

    val FIM_STOPS: List<String> = listOf(
        "<|endoftext|>", "<|fim_pad|>", "<|file_sep|>", "<|im_end|>",
        "<|fim_prefix|>", "<|fim_suffix|>", "<|fim_middle|>", "<|repo_name|>"
    )

    /** Тег языка для ограждения ```tag. */
    fun tag(lang: Lang): String = when (lang) {
        Lang.PYTHON -> "python"
        Lang.JS -> "javascript"
        Lang.HTML -> "html"
        Lang.CSS -> "css"
        Lang.CPP -> "cpp"
        Lang.CSHARP -> "csharp"
        Lang.TEXT -> ""
    }

    private fun fenced(lang: Lang, code: String): String = "```" + tag(lang) + "\n" + code.trimEnd('\n') + "\n```"

    /** Если кода слишком много, оставляем начало и конец, середину помечаем. */
    fun limitCode(code: String, maxChars: Int = MAX_CODE_CHARS): String {
        if (code.length <= maxChars) return code
        val head = maxChars * 2 / 3
        val tail = maxChars - head
        return code.substring(0, head).trimEnd() + "\n… (часть кода пропущена) …\n" + code.substring(code.length - tail).trimStart()
    }

    /** Инструкция ставится ПОСЛЕ кода (маленькие модели лучше ей следуют), коротко повторяется и до него. */
    private fun task(head: String, lang: Lang, code: String, tail: String, maxChars: Int = MAX_CODE_CHARS): String =
        head + "\n\n" + fenced(lang, limitCode(code, maxChars)) + "\n\n" + tail

    /** Лимит кода для «Объясни»: код подрезается (начало и конец) под окно, чтобы заголовок и ограждения не терялись. */
    fun explainChars(nCtx: Int): Int = minOf(MAX_CODE_CHARS, codeCharsFor(nCtx, EXPLAIN))

    fun explain(lang: Lang, code: String, maxChars: Int = MAX_CODE_CHARS, nCtx: Int = 4096): List<Pair<String, String>> =
        build(code, lang, true, task("Объясни, что делает этот код.", lang, code, "Объясни, что делает код выше, по-русски. Не повторяй код и не используй блоки кода и заголовки. Формат: первая строка «Суть: …» одной фразой, затем 3-5 коротких пунктов «- …» по шагам. Весь ответ не длиннее 8 строк.", maxChars), EXPLAIN, nCtx)

    fun fix(lang: Lang, code: String, error: String? = null, nCtx: Int = 4096): List<Pair<String, String>> {
        val err = if (!error.isNullOrBlank()) " Известная ошибка: $error." else ""
        return build(
            code + " " + (error ?: ""), lang, false,
            task(
                    "Исправь ошибки в этом коде.", lang, code,
                    "Найди и исправь ошибки в коде выше: синтаксис, границы циклов и индексов (range(1, ...) пропускает первый элемент, <= выходит за массив), " +
                        "незакрытые теги и скобки, забытые import, неверные имена, устаревший API.$err " +
                        (if (lang == Lang.PYTHON && RE_AIOGRAM.containsMatchIn(code) && !RE_HIKKA.containsMatchIn(code)) "Если код на aiogram 2, перепиши его на aiogram 3 по эталону из системного сообщения. " else "") +
                        "Исправление должно быть реальным: исправленный код обязан отличаться от исходного. Имена функций, классов и аргументов не меняй. " +
                        "Выведи сначала блок с ВЕСЬ исправленным кодом, затем одной строкой «Причины: …» через точку с запятой. Больше ничего не пиши."
            ),
            EDIT, nCtx
        )
    }

    fun optimize(lang: Lang, code: String, nCtx: Int = 4096): List<Pair<String, String>> =
        build(
            code, lang, false,
            task(
                "Упрости и оптимизируй этот код.", lang, code,
                "Упрости и оптимизируй код выше, не меняя его поведения: вложенные циклы замени на set, dict, any или генератор, ненужные переменные убери. " +
                    "Имена функций и аргументов НЕ меняй, верни ВЕСЬ код. $CODE_ONLY"
            ),
            EDIT, nCtx
        )

    /** Пример формата для «Добавь комментарии»: вход и выход одним куском (знак комментария зависит от языка). */
    private fun commentExample(lang: Lang): String = when (lang) {
        Lang.PYTHON -> "Пример.\nБыло:\nx = 1\nfor i in range(x):\n    print(i)\nСтало:\n# задаём число повторов\nx = 1\n# перебираем числа по очереди\nfor i in range(x):\n    # печатаем текущее число\n    print(i)"
        Lang.HTML -> "Пример.\nБыло:\n<nav><a href=\"/\">Главная</a></nav>\nСтало:\n<!-- меню сайта -->\n<nav><a href=\"/\">Главная</a></nav>"
        Lang.CSS -> "Пример.\nБыло:\n.a { color: red; }\nСтало:\n/* красный текст */\n.a { color: red; }"
        else -> "Пример.\nБыло:\nlet x = 1;\nx++;\nСтало:\n// начальное значение\nlet x = 1;\n// увеличиваем на единицу\nx++;"
    }

    fun comment(lang: Lang, code: String, nCtx: Int = 4096): List<Pair<String, String>> =
        build(
            code, lang, false,
            task(
                "Добавь комментарии к этому коду.", lang, code,
                "Добавь комментарии на русском: над КАЖДОЙ логической строкой и каждым блоком кода выше поставь отдельную строку-комментарий, что она делает. " +
                    "Выведи весь код целиком, включая import и пустые строки. Код не меняй вообще: ни имён, ни строк, ни порядка, только добавляй строки комментариев. Docstring не заменяют комментарии. ${commentExample(lang)}\n$CODE_ONLY"
            ),
            EDIT, nCtx
        )

    fun tests(lang: Lang, code: String, nCtx: Int = 4096): List<Pair<String, String>> {
        val how = when (lang) {
            Lang.PYTHON -> "Используй pytest или unittest."
            Lang.JS -> "Используй простые проверки через console.assert, без внешних библиотек."
            else -> "Используй стандартные средства языка."
        }
        return build(code, lang, false, task("Напиши тесты для этого кода.", lang, code, "Напиши тесты для кода выше. $how Покрой обычные и граничные случаи. $TESTS_ONLY"), EDIT, nCtx)
    }

    /**
     * Генерация страницы или скрипта по описанию. [fragment] = true: результат вставляется в уже непустой файл,
     * поэтому нужен только фрагмент, без обвязки документа.
     */
    fun generate(description: String, lang: Lang, fragment: Boolean = false, nCtx: Int = 4096): List<Pair<String, String>> {
        val what = if (fragment) when (lang) {
            Lang.HTML, Lang.TEXT -> "фрагмент HTML для вставки в существующий файл: только нужная разметка (при необходимости с <style> и <script>), без <!DOCTYPE>, <html>, <head> и <body>"
            Lang.CSS -> "фрагмент CSS для вставки в существующий файл: только нужные правила, без HTML"
            Lang.JS -> "фрагмент JavaScript для вставки в существующий файл: только нужный код, без HTML и тега <script>"
            Lang.PYTHON -> "фрагмент Python для вставки в существующий файл: только нужные функции или классы, без повтора всего файла; токены и ключи только из os.environ"
            else -> "фрагмент кода на этом языке для вставки в существующий файл, без обвязки всего файла"
        } else when (lang) {
            Lang.HTML, Lang.TEXT -> "единый HTML-файл: разметка, CSS в <style> и JavaScript в <script>, адаптивная вёрстка для телефона (meta viewport), красивый современный вид, без внешних зависимостей и CDN"
            Lang.CSS -> "один CSS-файл: готовые стили, без HTML и без внешних зависимостей"
            Lang.JS -> "один JavaScript-файл, готовый к запуску (браузер или Node), без HTML-обвязки и внешних зависимостей"
            Lang.PYTHON -> "один Python-файл, полностью готовый к запуску, с блоком if __name__ == \"__main__\" там, где это уместно; токены и ключи только из os.environ"
            else -> "один файл на этом языке, полностью готовый к запуску"
        }
        // Lang.TEXT просит единый HTML-файл: каркас aiogram ему противоречит, поэтому для него не подмешивается
        val scaffoldLang = if (lang == Lang.TEXT) Lang.HTML else lang
        return build(description, scaffoldLang, false, "Задача: $description\n\nСделай $what. $CODE_ONLY", PAGE, nCtx)
    }

    /** Сколько символов файла класть в контекст чата при окне [nCtx]. */
    fun fileContextChars(nCtx: Int): Int = if (nCtx <= SMALL_CTX) 2000 else if (nCtx >= LARGE_CTX) 7000 else 4500

    /**
     * Системное сообщение с приложенным файлом для вопросов в чате. Каркас по теме подмешивается только если после файла
     * остаётся место (резерв под историю и вопрос); иначе остаётся база. Для HTML/JS/CSS ключевые слова ищутся только в вопросе.
     */
    fun withFileContext(name: String, lang: Lang, code: String, maxChars: Int = 4500, userText: String = "", nCtx: Int = 4096): String {
        val tail = "\n\nПользователь открыл файл «" + name + "». Отвечай с учётом его содержимого:\n" + fenced(lang, limitCode(code, maxChars))
        val room = nCtx - forCtx(CHAT, nCtx).maxTokens - 64 - CHAT_RESERVE_TOKENS - AiLogic.estimateTokens(tail)
        val text = if (lang == Lang.PYTHON || lang == Lang.TEXT) userText + "\n" + code else userText
        return systemFor(text, lang, true, room, force = true) + tail
    }

    /** Шаблон быстрых подсказок чата. */
    fun quickAsk(kind: String): String = when (kind) {
        "explain" -> "Объясни, что делает код из открытого файла."
        "fix" -> "Найди ошибки в коде из открытого файла и покажи исправленный код."
        "page" -> "Сделай страницу: "
        "bot" -> "Напиши Telegram-бота на aiogram 3: "
        "game" -> "Напиши игру на pgame: "
        else -> ""
    }

    /** FIM-промпт Qwen: префикс ограничен последними символами, суффикс первыми. */
    fun fim(prefix: String, suffix: String): String {
        val p = if (prefix.length > FIM_MAX_PREFIX) prefix.substring(prefix.length - FIM_MAX_PREFIX) else prefix
        val s = if (suffix.length > FIM_MAX_SUFFIX) suffix.substring(0, FIM_MAX_SUFFIX) else suffix
        return "<|fim_prefix|>" + p + "<|fim_suffix|>" + s + "<|fim_middle|>"
    }
}
