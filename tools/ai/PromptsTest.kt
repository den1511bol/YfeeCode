// YfeeCode — developer: @yfeeeee
// Prompts/AiLogic budgets for windows 2048/4096/6144. Run: tools/ai/run_tests.sh
import dev.yfeeeee.yfeecode.Lang
import dev.yfeeeee.yfeecode.ai.*
var fails = 0
fun check(n: String, c: Boolean) { if (!c) { fails++; println("FAIL: $n") } else println("ok: $n") }
fun main() {
    val a = "Вот код:\n```python\ndef f():\n    return 1\n```\nПричины: ошибка"
    val s = AiLogic.parse(a)
    check("3 segs", s.size == 3)
    check("code text", (s[1] as Segment.Code).code == "def f():\n    return 1" && (s[1] as Segment.Code).lang == "python" && (s[1] as Segment.Code).closed)
    val st = AiLogic.parse("Привет\n```html\n<div>\n  <p>")
    check("unclosed", st.size == 2 && !(st[1] as Segment.Code).closed && (st[1] as Segment.Code).code == "<div>\n  <p>")
    check("firstCode unclosed", AiLogic.firstCode("```js\nlet a=1;") == "let a=1;")
    check("firstCode none", AiLogic.firstCode("просто текст") == null)
    check("extractEdit nofence", AiLogic.extractEdit("print(1)\n") == "print(1)")
    check("extractEdit fence", AiLogic.extractEdit("```\nx=1\n```") == "x=1")
    check("afterCode", AiLogic.afterCode(a) == "Причины: ошибка")
    val h = listOf("system" to "S".repeat(300), "user" to "a".repeat(300), "assistant" to "b".repeat(300), "user" to "c".repeat(300), "assistant" to "d".repeat(300), "user" to "last")
    val t = AiLogic.trimHistory(h, 330)
    check("trim keeps sys+last", t.first().first == "system" && t.last().second == "last")
    check("trim drops old", t.size < h.size && t.getOrNull(1)?.first != "assistant")
    println(t.map { it.first + ":" + it.second.take(1) })
    check("trim big budget", AiLogic.trimHistory(h, 100000).size == h.size)
    check("trunc unclosed", AiLogic.looksTruncated("```py\nx=("))
    check("trunc ok", !AiLogic.looksTruncated("```py\nx=(1)\n```\nГотово."))
    check("trunc limit", AiLogic.looksTruncated("Привет", true))
    val fim = Prompts.fim("a".repeat(2000), "b".repeat(900))
    check("fim", fim.startsWith("<|fim_prefix|>") && fim.endsWith("<|fim_middle|>") && fim.length == 14 + 1500 + 14 + 500 + 14)
    check("cleanFim", AiLogic.cleanFim("    return 1<|endoftext|>junk") == "    return 1")
    check("fitLast", AiLogic.fitLast(listOf("system" to "s", "user" to "x".repeat(9000)), 1000).last().second.length < 3100)
    check("gen", Prompts.generate("кнопка", Lang.HTML).size == 2 && Prompts.fix(Lang.PYTHON, "x", "err").last().second.contains("```python"))
    // ---- новые случаи ----
    val sys = Prompts.systemFor("x", Lang.PYTHON)
    check("SYSTEM: нет «только блок» и js", !sys.contains("только блок") && sys.contains("```javascript") && !sys.contains("```js"))
    // A: размеры правок от окна
    check("editMax 2048 ~1500", Prompts.editMaxChars(2048) in 1300..1700)
    check("editMax 4096 = 3500", Prompts.editMaxChars(4096) == 3500)
    for (nctx in listOf(2048, 4096, 6144)) {
        val code = "x = 1\n".repeat(Prompts.editMaxChars(nctx) / 6)
        val bud = nctx - Prompts.forCtx(Prompts.EDIT, nctx).maxTokens - 64
        for ((nm, m) in listOf("fix" to Prompts.fix(Lang.PYTHON, code, "строка 3: ошибка"), "opt" to Prompts.optimize(Lang.PYTHON, code), "com" to Prompts.comment(Lang.PYTHON, code), "tests" to Prompts.tests(Lang.PYTHON, code)))
            check("fits $nm $nctx (${AiLogic.promptTokens(m)} <= $bud)", AiLogic.fits(m, bud))
        val big = "x = 1\n".repeat(Prompts.editMaxChars(nctx) / 6 + 400)
        if (nctx == 2048) check("too big 2048 not fits", !AiLogic.fits(Prompts.fix(Lang.PYTHON, big), bud))
    }
    // инструкция после кода
    val fx = Prompts.fix(Lang.PYTHON, "a=1", "e").last().second
    check("fix: инструкция после кода", fx.lastIndexOf("Причины") > fx.lastIndexOf("```") && fx.indexOf("```") > fx.indexOf("Исправь"))
    val op = Prompts.optimize(Lang.JS, "a=1").last().second
    check("optimize: CODE_ONLY после кода", op.lastIndexOf("ТОЛЬКО") > op.lastIndexOf("```"))
    check("fix без CODE_ONLY", !fx.contains("ТОЛЬКО один блок"))
    // F
    val tt = Prompts.tests(Lang.PYTHON, "def f(): pass").last().second
    check("tests: не повторять код", tt.contains("исходный код не повторяй") && tt.contains("в конец этого файла") && tt.lastIndexOf("исходный код") > tt.lastIndexOf("```"))
    // G
    val gj = Prompts.generate("таймер", Lang.JS).last().second
    check("gen js: не HTML", gj.contains("JavaScript-файл") && !gj.contains("единый HTML"))
    check("gen css", Prompts.generate("тема", Lang.CSS).last().second.contains("CSS-файл"))
    check("gen html full", Prompts.generate("страница", Lang.HTML).last().second.contains("единый HTML-файл"))
    val gf = Prompts.generate("кнопка", Lang.HTML, fragment = true).last().second
    check("gen html fragment", gf.contains("без <!DOCTYPE>") && gf.contains("фрагмент HTML") && !gf.contains("единый"))
    check("gen js fragment", Prompts.generate("f", Lang.JS, true).last().second.contains("без HTML"))
    check("gen py fragment", Prompts.generate("f", Lang.PYTHON, true).last().second.contains("фрагмент Python"))
    // S
    for (st in listOf("<|fim_prefix|>", "<|fim_suffix|>", "<|fim_middle|>", "<|repo_name|>")) check("stop $st", st in Prompts.FIM_STOPS)
    check("cleanFim stop middle", AiLogic.cleanFim("abc<|fim_middle|>zzz") == "abc")
    // J: cleanFim
    check("cleanFim keeps \\n", AiLogic.cleanFim("    x = 1\n", suffix = "y = 2") == "    x = 1\n")
    check("cleanFim trims spaces keeps \\n", AiLogic.cleanFim("x = 1\n   ", suffix = "y") == "x = 1\n")
    check("cleanFim suffix newline strips", AiLogic.cleanFim("x = 1\n", suffix = "\nrest") == "x = 1")
    check("cleanFim default", AiLogic.cleanFim("return 1  \t") == "return 1")
    check("cleanFim stop+nl", AiLogic.cleanFim("a\n<|endoftext|>x") == "a\n")
    // J: extractEdit
    check("extractEdit orig trailing nl", AiLogic.extractEdit("```python\nx = 1\n```", "x = 0\n") == "x = 1\n")
    check("extractEdit no orig", AiLogic.extractEdit("```python\nx = 1\n```") == "x = 1")
    check("extractEdit restores indent", AiLogic.extractEdit("```python\nif a:\n    b()\n```", "    if a:\n        c()\n") == "    if a:\n        b()\n")
    check("extractEdit keeps indent when ok", AiLogic.extractEdit("```python\n    x = 1\n```", "    x = 0") == "    x = 1")
    check("extractEdit mid-line sel", AiLogic.extractEdit("```python\nx = 1\n```", "x = 0") == "x = 1")
    check("restoreShape blank", AiLogic.restoreShape("x", "  \n") == "x")
    check("extractEdit tabs", AiLogic.extractEdit("```\na\n\tb\n```", "\ta\n\t\tb\n") == "\ta\n\t\tb\n")
    // ---- systemFor, каркасы, FIM малой модели ----
    check("systemFor: база без каркаса", Prompts.systemFor("кнопка на css", Lang.CSS).length < 800 && !Prompts.systemFor("функция is_prime", Lang.PYTHON).contains("Эталон"))
    check("systemFor aiogram", Prompts.systemFor("бот на aiogram 3", Lang.PYTHON).contains("StatesGroup") && Prompts.systemFor("Telegram-бот", Lang.TEXT).contains("asyncio.run(main())") || Prompts.systemFor("Telegram-бот", Lang.TEXT).contains("asyncio.run()"))
    check("systemFor hikka", Prompts.systemFor("модуль для Heroku", Lang.PYTHON).contains("@loader.tds") && !Prompts.systemFor("модуль для Heroku", Lang.PYTHON).contains("StatesGroup"))
    check("systemFor telebot", Prompts.systemFor("бот на pyTelegramBotAPI", Lang.PYTHON).contains("import telebot") && !Prompts.systemFor("бот на pyTelegramBotAPI", Lang.PYTHON).contains("StatesGroup"))
    check("systemFor js не получает каркас", !Prompts.systemFor("telegram bot", Lang.JS).contains("Эталон"))
    check("systemFor prose=false", !Prompts.systemFor("x", Lang.PYTHON, prose = false).contains("пояснения по-русски") && Prompts.systemFor("x", Lang.PYTHON).contains("пояснения по-русски"))
    check("generate aiogram каркас в system", Prompts.generate("бот на aiogram 3", Lang.PYTHON)[0].second.contains("Router"))
    check("generate без токенов: нет каркаса", !Prompts.generate("is_prime", Lang.PYTHON)[0].second.contains("Эталон"))
    check("база system компактна", AiLogic.estimateTokens(Prompts.systemFor("x", Lang.PYTHON)) in 100..300)
    val big2048 = AiLogic.estimateTokens(Prompts.systemFor("aiogram", Lang.PYTHON))
    check("каркас aiogram влезает в 2048 с запасом ($big2048)", big2048 + 200 + Prompts.forCtx(Prompts.PAGE, 2048).maxTokens < 2048)
    check("file ctx использует systemFor", Prompts.withFileContext("a.py", Lang.PYTHON, "from aiogram import Bot", 2000, "добавь команду").contains("Эталон aiogram 3"))
    check("fim small spec", Prompts.fimSpec(2048).maxTokens == 48 && Prompts.fimSpec(4096).maxTokens == 128)
    check("fim small stops", "```" !in Prompts.fimStops(2048) && "\n\n" !in Prompts.fimStops(2048) && Prompts.fimBlankStop(2048) && !Prompts.fimBlankStop(4096) && "\n\n" !in Prompts.fimStops(4096) && Prompts.fimStops(4096) == Prompts.FIM_STOPS)
    check("EXPLAIN 2048 бюджет", Prompts.EXPLAIN.maxTokens in 600..720 && Prompts.codeCharsFor(2048, Prompts.EXPLAIN) >= 1500)
    check("comment: пример и #", Prompts.comment(Lang.PYTHON, "a = 1").last().second.contains("# ") && Prompts.comment(Lang.JS, "a").last().second.contains("// "))
    check("fix: реальное исправление", Prompts.fix(Lang.PYTHON, "x", null).last().second.contains("ВЕСЬ") && Prompts.optimize(Lang.PYTHON, "x").last().second.contains("НЕ меняй"))
    // fitLast прежний контракт
    check("fitLast still ok", AiLogic.fitLast(listOf("system" to "s", "user" to "hi"), 1000).size == 2)
    check("explain after code", Prompts.explain(Lang.PYTHON, "a=1").last().second.let { it.lastIndexOf("Объясни") > it.lastIndexOf("```") })
    check("withFileContext", Prompts.withFileContext("a.py", Lang.PYTHON, "x=1", 100).contains("```python"))
    

    // ---- каркас и бюджет контекста (ревью 40a4962) ----
    val bot10 = "import asyncio, os\nfrom aiogram import Bot, Dispatcher\nbot = Bot(token=os.environ['BOT_TOKEN'])\ndp = Dispatcher()\n@dp.message()\nasync def h(m):\n    await m.answer('hi')\nasync def main():\n    await dp.start_polling(bot)\nasyncio.run(main())\n"
    for (nctx in listOf(2048, 4096, 6144)) {
        val bud = nctx - Prompts.forCtx(Prompts.EDIT, nctx).maxTokens - 64
        for ((nm, m) in listOf("fix" to Prompts.fix(Lang.PYTHON, bot10, null, nctx), "opt" to Prompts.optimize(Lang.PYTHON, bot10, nctx), "com" to Prompts.comment(Lang.PYTHON, bot10, nctx), "tests" to Prompts.tests(Lang.PYTHON, bot10, nctx))) {
            check("bot10 $nm $nctx fits (${AiLogic.promptTokens(m)} <= $bud)", AiLogic.fits(m, bud))
            check("bot10 $nm $nctx sys with scaffold", m[0].second.contains("Эталон aiogram 3"))
        }
        // максимальный по размеру код про бота: каркас уступает место, но не TOO_BIG
        val maxBot = ("from aiogram import Bot\n" + "x = 1\n".repeat(Prompts.editMaxChars(nctx) / 6)).take(Prompts.editMaxChars(nctx))
        for ((nm, m) in listOf("fix" to Prompts.fix(Lang.PYTHON, maxBot, "e", nctx), "opt" to Prompts.optimize(Lang.PYTHON, maxBot, nctx), "com" to Prompts.comment(Lang.PYTHON, maxBot, nctx)))
            check("maxBot $nm $nctx fits (${AiLogic.promptTokens(m)} <= $bud)", AiLogic.fits(m, bud))
        val maxT = maxBot.take(Prompts.testsMaxChars(nctx))
        check("maxBot tests $nctx fits", AiLogic.fits(Prompts.tests(Lang.PYTHON, maxT, nctx), bud))
    }
    // короткий каркас на малом окне (полный 2048 не влезает с кодом бота)
    val s2048 = Prompts.fix(Lang.PYTHON, bot10, null, 2048)[0].second
    check("2048: короткий каркас (${AiLogic.estimateTokens(s2048)} ток)", s2048.contains("Эталон aiogram 3") && !s2048.contains("StatesGroup"))
    check("4096: полный каркас", Prompts.fix(Lang.PYTHON, bot10, null, 4096)[0].second.contains("StatesGroup"))
    check("hikka short 2048", Prompts.fix(Lang.PYTHON, "from .. import loader\n@loader.tds\nclass A(loader.Module): pass", null, 2048)[0].second.contains("@loader.tds") && Prompts.fix(Lang.PYTHON, "from .. import loader\n@loader.tds\nclass A(loader.Module): pass", null, 2048)[0].second.length < Prompts.systemFor("heroku", Lang.PYTHON).length)
    // чат: файл + каркас в бюджет окна (system + файл + резерв под вопрос/историю)
    val fileBot = "from aiogram import Bot, Dispatcher\n" + "x = 1\n".repeat(600)
    for (nctx in listOf(2048, 4096, 6144)) {
        val sysF = Prompts.withFileContext("bot.py", Lang.PYTHON, fileBot, Prompts.fileContextChars(nctx), "добавь команду /help для бота", nctx)
        val hist = listOf("system" to sysF, "user" to "добавь команду /help для бота")
        val bud = nctx - Prompts.forCtx(Prompts.CHAT, nctx).maxTokens - 64
        check("chat file $nctx fits (${AiLogic.promptTokens(hist)} <= $bud)", AiLogic.fits(hist, bud))
        check("chat file $nctx: system целиком (без обрезки fitLast)", AiLogic.fitLast(AiLogic.trimHistory(hist, bud), bud) == hist)
        check("chat file $nctx keeps file", sysF.contains("```python"))
    }
    check("chat file 4096: каркас есть", Prompts.withFileContext("bot.py", Lang.PYTHON, "from aiogram import Bot", 4500, "бот", 4096).contains("StatesGroup"))
    check("chat 2048 файл: каркас не раздувает", AiLogic.estimateTokens(Prompts.withFileContext("bot.py", Lang.PYTHON, fileBot, 2000, "бот", 2048)) < 2048 - 640 - 64 - 250)
    // чат про бота при открытом HTML/JS файле: каркас по ключевым словам вопроса
    check("chat html файл + вопрос про бота", Prompts.withFileContext("a.html", Lang.HTML, "<p>hi</p>", 2000, "напиши бота на aiogram", 4096).contains("Эталон aiogram 3"))
    check("chat html файл без вопроса про бота", !Prompts.withFileContext("a.html", Lang.HTML, "<p>bot</p>", 2000, "поправь стиль", 4096).contains("Эталон"))
    check("chatSystem html + бот", Prompts.chatSystem("напиши телеграм бота", Lang.HTML, 4096).contains("Эталон aiogram 3") && !Prompts.chatSystem("кнопка", Lang.HTML, 4096).contains("Эталон"))
    val cs = Prompts.chatSystem("бот на aiogram", Lang.PYTHON, 2048)
    check("chatSystem 2048 + история влезают (${AiLogic.estimateTokens(cs)})", AiLogic.estimateTokens(cs) <= 2048 - 640 - 64 - 400)
    // explain: система + код в бюджет, заголовок и ограждение целы
    for (nctx in listOf(2048, 4096, 6144)) {
        val code = "from aiogram import Bot\n" + "y = 2\n".repeat(2000)
        val m = Prompts.explain(Lang.PYTHON, code, Prompts.explainChars(nctx), nctx)
        val bud = nctx - Prompts.forCtx(Prompts.EXPLAIN, nctx).maxTokens - 64
        check("explain $nctx fits (${AiLogic.promptTokens(m)} <= $bud)", AiLogic.fits(m, bud))
        val cut = AiLogic.fitLast(AiLogic.trimHistory(m, bud), bud)
        check("explain $nctx не режется fitLast", cut == m && cut.last().second.startsWith("Объясни, что делает этот код.\n\n```python"))
    }
    // generate 2048 с aiogram
    val g = Prompts.generate("бот на aiogram 3 с командой /start", Lang.PYTHON, nCtx = 2048)
    check("generate 2048 fits (${AiLogic.promptTokens(g)})", AiLogic.fits(g, 2048 - Prompts.forCtx(Prompts.PAGE, 2048).maxTokens - 64) && g[0].second.contains("Эталон aiogram 3"))
    // FIM: пустая строка как стоп, но не ведущие переводы строк
    check("fim blank: cut", AiLogic.cleanFim("x = 1\n\nzzz", suffix = "", blankStop = true) == "x = 1")
    check("fim blank: leading nl kept", AiLogic.cleanFim("\n\n    x = 1\n\ndef f(): pass", suffix = "", blankStop = true) == "\n\n    x = 1")
    check("fim blank off", AiLogic.cleanFim("x\n\ny", blankStop = false) == "x\n\ny")
    check("fim stops param", AiLogic.cleanFim("a```b", Prompts.fimStops(2048), "", true) == "a")
    check("fim: ``` не нативный стоп", !Prompts.fimStops(2048).contains("```"))
    check("fim: ответ с ограждением не пуст", AiLogic.cleanFim("```python\nx = 1\n```\nlol", Prompts.fimStops(2048), "", true) == "x = 1")
    check("fim: ограждение после пустых строк", AiLogic.cleanFim("\n```py\nx = 1\ny = 2\n```", Prompts.fimStops(2048), "", true) == "x = 1\ny = 2")
    check("fim: только открывающее ограждение", AiLogic.cleanFim("```python", Prompts.fimStops(2048), "", true) == "")
    check("fim: закрытие посреди", AiLogic.cleanFim("x = 1```zz", Prompts.fimStops(2048), "", true) == "x = 1")
    // правки: код длиной лимита проходит строгую проверку fits (кириллица и латиница)
    for (nctx in listOf(2048, 4096, 6144)) for (lang in listOf(Lang.PYTHON, Lang.JS, Lang.HTML, Lang.CSS, Lang.TEXT)) {
        val bud = nctx - Prompts.forCtx(Prompts.EDIT, nctx).maxTokens - 64
        for (line in listOf("import aiogram бот телеграм\n", "x = 1\n")) {
            val me = Prompts.editMaxChars(nctx)
            val code = line.repeat(me / line.length + 1).take(me)
            val ms = listOf(Prompts.comment(lang, code, nctx), Prompts.fix(lang, code, null, nctx), Prompts.optimize(lang, code, nctx))
            for ((i, m) in ms.withIndex()) check("edit#$i $nctx $lang fits (${AiLogic.promptTokens(m)} <= $bud)", AiLogic.fits(m, bud))
            val mt = Prompts.testsMaxChars(nctx)
            val ct = line.repeat(mt / line.length + 1).take(mt)
            val tm = Prompts.tests(lang, ct, nctx)
            check("tests $nctx $lang fits (${AiLogic.promptTokens(tm)} <= $bud)", AiLogic.fits(tm, bud))
        }
    }
    check("generate TEXT + бот без aiogram", !Prompts.generate("страница про бота", Lang.TEXT, nCtx = 4096)[0].second.contains("Эталон aiogram"))
    check("generate PYTHON + бот с aiogram", Prompts.generate("бот на aiogram", Lang.PYTHON, nCtx = 4096)[0].second.contains("Эталон aiogram 3"))
    // ---- pgame ----
    val gq = "Напиши игру змейка"
    val sg4 = Prompts.systemFor(gq, Lang.PYTHON, true, 4096 - 640 - 64 - 400)
    val sg2 = Prompts.systemFor(gq, Lang.PYTHON, true, 600)
    println("game sys 4096: ${AiLogic.estimateTokens(sg4)} ток; 2048: ${AiLogic.estimateTokens(sg2)} ток; база ${AiLogic.estimateTokens(Prompts.systemFor("x", Lang.PYTHON))}")
    check("game 4096: полный каркас", sg4.contains("Эталон игры на pgame") && sg4.contains("TileMap") && sg4.contains("Camera"))
    check("game 2048: укороченный каркас", sg2.contains("Эталон игры на pgame") && !sg2.contains("TileMap"))
    check("game 2048: влезает вместе с задачей", AiLogic.estimateTokens(sg2) + 300 + Prompts.forCtx(Prompts.PAGE, 2048).maxTokens + 64 < 2048)
    check("game полный каркас <= 600 ток", AiLogic.estimateTokens(sg4) - AiLogic.estimateTokens(Prompts.systemFor("x", Lang.PYTHON)) <= 600)
    check("game короткий <= 300 ток", AiLogic.estimateTokens(sg2) - AiLogic.estimateTokens(Prompts.systemFor("x", Lang.PYTHON)) <= 300)
    check("game нет каркаса при узком окне", !Prompts.systemFor(gq, Lang.PYTHON, true, 300).contains("pgame"))
    for (q in listOf("сделай платформер", "игра flappy", "напиши шутер с джойстиком", "pygame змейка", "game на pgame", "напиши игру про бота на pgame"))
        check("game kw: $q", Prompts.systemFor(q, Lang.PYTHON).contains("Эталон игры на pgame"))
    for (q in listOf("бот на aiogram 3", "модуль для Heroku", "игра в Telegram-боте угадай число", "напиши скрипт сортировки", "посчитай простые числа", "telebot бот"))
        check("не game: $q", !Prompts.systemFor(q, Lang.PYTHON).contains("pgame"))
    check("game не для html без force", !Prompts.systemFor(gq, Lang.HTML).contains("pgame") && Prompts.systemFor(gq, Lang.HTML, force = true).contains("pgame"))
    check("chatSystem game", Prompts.chatSystem(gq, Lang.PYTHON, 4096).contains("Эталон игры на pgame") && Prompts.chatSystem(gq, Lang.PYTHON, 2048).contains("Эталон игры на pgame"))
    check("generate game каркас", Prompts.generate("игра flappy", Lang.PYTHON, nCtx = 2048)[0].second.contains("pgame") && Prompts.generate("игра flappy", Lang.PYTHON, nCtx = 4096)[0].second.contains("TileMap"))
    check("quickAsk game", Prompts.quickAsk("game").startsWith("Напиши игру"))
    check("plain pygame каркас", Prompts.systemFor("Напиши на чистом pygame игру", Lang.PYTHON).contains("обычном pygame") && !Prompts.systemFor("Напиши на чистом pygame игру", Lang.PYTHON).contains("from pgame"))
    java.io.File("/tmp/ai/g/sys_full.txt").writeText(sg4); java.io.File("/tmp/ai/g/sys_short.txt").writeText(sg2)
    // ---- большие окна (7B на 10+ ГБ ОЗУ: 6144) ----
    check("editMax 6144 = 5000", Prompts.editMaxChars(6144) == 5000)
    check("editMax 4096 прежний 3500", Prompts.editMaxChars(4096) == 3500 && Prompts.editMaxChars(2048) in 1300..1700)
    check("forCtx 6144 EDIT 1536", Prompts.forCtx(Prompts.EDIT, 6144).maxTokens == 1536 && Prompts.forCtx(Prompts.EDIT, 6144).temperature == Prompts.EDIT.temperature)
    check("forCtx 6144 PAGE 2000 / CHAT 900", Prompts.forCtx(Prompts.PAGE, 6144).maxTokens == 2000 && Prompts.forCtx(Prompts.CHAT, 6144).maxTokens == 900)
    check("forCtx 4096 не меняет", Prompts.forCtx(Prompts.EDIT, 4096) == Prompts.EDIT && Prompts.forCtx(Prompts.CHAT, 4096) == Prompts.CHAT && Prompts.forCtx(Prompts.PAGE, 4096) == Prompts.PAGE)
    check("forCtx 2048 PAGE 1100", Prompts.forCtx(Prompts.PAGE, 2048).maxTokens == 1100)
    check("fileContextChars 2000/4500/7000", Prompts.fileContextChars(2048) == 2000 && Prompts.fileContextChars(4096) == 4500 && Prompts.fileContextChars(6144) == 7000)
    val fileBig = "from aiogram import Bot\n" + "x = 1\n".repeat(2000)
    run {
        val sysF = Prompts.withFileContext("bot.py", Lang.PYTHON, fileBig, Prompts.fileContextChars(6144), "добавь команду /help для бота", 6144)
        val hist = listOf("system" to sysF, "user" to "добавь команду /help для бота")
        val bud = 6144 - Prompts.forCtx(Prompts.CHAT, 6144).maxTokens - 64
        check("chat file 6144 большой файл влезает (${AiLogic.promptTokens(hist)} <= $bud)", AiLogic.fits(hist, bud))
        check("chat 6144: каркас aiogram подмешан", sysF.contains("Эталон aiogram 3"))
    }
    run {
        val g = Prompts.generate("игра змейка на pgame", Lang.PYTHON, nCtx = 6144)
        val bud = 6144 - Prompts.forCtx(Prompts.PAGE, 6144).maxTokens - 64
        check("generate 6144 fits (${AiLogic.promptTokens(g)} <= $bud)", AiLogic.fits(g, bud) && g[0].second.contains("pgame"))
    }
    check("chatSystem 6144 тянет полный каркас", Prompts.chatSystem("бот на aiogram", Lang.PYTHON, 6144).length >= Prompts.chatSystem("бот на aiogram", Lang.PYTHON, 2048).length)
    for (nctx in listOf(2048, 4096, 6144)) {
        val maxE = Prompts.editMaxChars(nctx)
        check("editMax $nctx растёт с окном", maxE >= 300 && (nctx < 6144 || maxE > Prompts.editMaxChars(4096)))
    }
    if (fails > 0) System.exit(1)
}
