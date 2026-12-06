// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

/** Offline rule-based hints. Returns short messages about the current code. */
object Hints {

    fun analyze(code: String, lang: Lang, cursorLine: Int): List<String> {
        val out = mutableListOf<String>()
        val lines = code.split("\n")
        val cur = lines.getOrNull(cursorLine)?.trim().orEmpty()

        // brackets balance (ignoring strings, simple)
        val stack = ArrayDeque<Char>()
        var quote: Char? = null
        for (ch in code) {
            if (quote != null) { if (ch == quote || ch == '\n') quote = null; continue }
            if (ch == '"' || ch == '\'') { quote = ch; continue }
            when (ch) {
                '(', '[', '{' -> stack.addLast(ch)
                ')', ']', '}' -> {
                    val open = stack.removeLastOrNull()
                    if (open == null || AutoFix.pairs[open] != ch)
                        out += "Лишняя или не парная скобка «$ch»"
                }
            }
        }
        if (stack.isNotEmpty()) out += "Не закрыта скобка «${stack.last()}»"

        when (lang) {
            Lang.PYTHON -> { pythonHints(cur, lines, cursorLine, out); pythonFile(code, out); pygameFile(code, out) }
            Lang.JS -> jsHints(cur, out)
            Lang.HTML -> htmlHints(code, out)
            Lang.CSS -> cssHints(cur, out)
            Lang.CPP -> cppHints(cur, code, out)
            Lang.CSHARP -> csHints(cur, code, out)
            else -> {}
        }
        return out.distinct().take(3)
    }

    private fun pythonHints(cur: String, lines: List<String>, idx: Int, out: MutableList<String>) {
        val blocks = listOf("def ", "class ", "if ", "elif ", "for ", "while ", "try", "except", "with ", "else", "finally")
        if (blocks.any { cur.startsWith(it) } && !cur.endsWith(":") && !cur.contains("#"))
            out += "Python: строка блока должна заканчиваться «:»"
        if (cur.startsWith("def ") && cur.endsWith(":")) {
            val next = lines.drop(idx + 1).firstOrNull { it.isNotBlank() }
            if (next == null || next.length - next.trimStart().length <= lines[idx].length - lines[idx].trimStart().length)
                out += "Python: после def нужно тело функции с отступом"
        }
        if (cur.startsWith("except") && lines.take(idx).none { it.trim().startsWith("try") })
            out += "Python: except без try выше"
        if (cur.startsWith("print ") && !cur.startsWith("print("))
            out += "Python 3: print нужно вызывать со скобками"
        if (cur.startsWith("async def") || cur.contains("await "))
            if (lines.none { it.contains("import asyncio") || it.contains("aiogram") || it.contains("pyrogram") })
                out += "Для async-кода обычно нужен import asyncio"
        if (cur.contains("= =") || Regex("\\bif .*[^=!<>]=[^=].*:").containsMatchIn(cur))
            out += "В условии, скорее всего, нужен «==» вместо «=»"
        if (cur.startsWith("@loader.command") || cur.startsWith("class ") && cur.contains("loader.Module"))
            out += "Heroku-модуль: нужен @loader.tds и strings = {\"name\": ...}"
    }

    /** Whole-file hints, mostly for Telegram bots. */
    private fun pythonFile(code: String, out: MutableList<String>) {
        if (Regex("""\d{8,}:[A-Za-z0-9_-]{30,}""").containsMatchIn(code))
            out += "Токен бота в коде! Храни его в token.txt и не выкладывай на GitHub"
        if (code.contains("TeleBot(") && !code.contains("polling"))
            out += "Бот создан, но не запущен: добавь bot.infinity_polling()"
        if (code.contains("aiogram") && code.contains("Dispatcher") &&
            !code.contains("start_polling") && !code.contains("run_polling"))
            out += "aiogram: не хватает запуска executor.start_polling(dp)"
        if (code.contains("time.sleep") && code.contains("async def"))
            out += "В async-коде вместо time.sleep используй await asyncio.sleep"
        if (code.contains("@loader.command") && !code.contains("loader.tds"))
            out += "Модуль Heroku: над классом нужен @loader.tds"
        if (Regex("""\bawait\b""").containsMatchIn(code) && !code.contains("async def") && !code.contains("async with"))
            out += "await используется вне async def"
        if (Regex("""open\([^)]*\)""").containsMatchIn(code) && !code.contains("with open") && code.contains("write"))
            out += "Файл лучше открывать через with open(...) as f:"
    }

    /** Pygame и pgame: типичные ошибки по тексту файла (только если есть import pygame или pgame). Developer: @yfeeeee */
    private fun pygameFile(code: String, out: MutableList<String>) {
        if (!PgDocs.used(code)) return
        val pgame = PgDocs.usesPgame(code)
        if (pgame) {
            if (code.contains("Scene") && !code.contains(".run(") && !code.contains(".push("))
                out += "pgame: игра не запущена, в конце нужен Game(\"Название\").run(Main())"
            if (Regex("""\btime\.sleep\(""").containsMatchIn(code))
                out += "pgame: не используй sleep, считай время через dt в update или Scene.after"
        }
        if (code.contains("display.set_mode")) {
            if (!Regex("""pygame\.init\(|display\.init\(""").containsMatchIn(code))
                out += "pygame: нет pygame.init() до set_mode (video system not initialized)"
            if (!code.contains("display.flip") && !code.contains("display.update"))
                out += "pygame: нет pygame.display.flip() в цикле, экран не обновится"
            if (Regex("""(?m)^[ \t]*while\b""").containsMatchIn(code) && !Regex("""event\.(get|poll|pump|wait)\(""").containsMatchIn(code))
                out += "pygame: в цикле нет pygame.event.get(), окно зависнет и не закроется"
        }
        if (Regex("""time\.(delay|wait)\(""").containsMatchIn(code))
            out += "pygame: вместо time.delay считай dt = clock.tick(60) / 1000 и двигай объекты на speed * dt"
        if (Regex("""pygame\.(midi|freetype|surfarray|sndarray)\b|import numpy""").containsMatchIn(code))
            out += "pygame в YfeeCode: midi, freetype, surfarray и numpy недоступны"
    }

    /** Объяснение типичной ошибки pygame по тексту лога графики (null, если нечего сказать). */
    fun pygameLogHint(log: String): String? = when {
        log.contains("video system not initialized") -> "Вызови pygame.init() до pygame.display.set_mode()."
        log.contains("display Surface quit") -> "Окно уже закрыто: не рисуй после pygame.quit() и выходи из цикла по событию QUIT."
        log.contains("No module named 'numpy'") || log.contains("No module named \"numpy\"") -> "numpy недоступен: используй обычные списки и math."
        log.contains("No module named 'pgame'") -> "pgame лежит в assets приложения: запускай файл кнопкой ▶ в YfeeCode, а не из терминала."
        log.contains("No such file or directory") && log.contains("png") -> "Картинка не найдена: положи файл рядом со скриптом или используй load_image с заглушкой."
        log.contains("mixer not initialized") -> "Звук недоступен: вызови pygame.mixer.init() или используй sfx() из pgame (без аудио он молчит)."
        else -> null
    }

    private fun cssHints(cur: String, out: MutableList<String>) {
        if (cur.isEmpty()) return
        if (!cur.endsWith(";") && !cur.endsWith("{") && !cur.endsWith("}") && !cur.endsWith(",") && cur.contains(":") && !cur.startsWith("/*"))
            out += "CSS: в конце свойства нужна «;»"
        if (cur.contains("colour") || cur.contains("backgroud") || cur.contains("bacground"))
            out += "CSS: опечатка в названии свойства (color, background)"
        if (Regex("""#[0-9a-fA-F]+""").find(cur)?.value?.length?.let { it - 1 !in listOf(3, 4, 6, 8) } == true)
            out += "CSS: цвет в hex должен иметь 3, 4, 6 или 8 символов"
        if (Regex("""\b(width|height|margin|padding|font-size|border-radius|top|left|right|bottom)\s*:\s*[1-9][0-9]*\s*;""").containsMatchIn(cur))
            out += "CSS: у числа нужна единица измерения (px, %, rem)"
        if (cur.contains(";;")) out += "CSS: лишняя «;»"
    }

    private fun jsHints(cur: String, out: MutableList<String>) {
        if (cur.startsWith("function") && !cur.contains("{") && !cur.endsWith("{"))
            out += "JS: после function(...) нужен блок { }"
        if ((cur.startsWith("const ") || cur.startsWith("let ") || cur.startsWith("var ")) &&
            !cur.endsWith(";") && !cur.endsWith(",") && !cur.endsWith("{") && !cur.endsWith("(") && cur.contains("="))
            out += "JS: в конце строки обычно ставят «;»"
        if (cur.contains("==") && !cur.contains("==="))
            out += "JS: лучше использовать «===» вместо «==»"
        if (cur.contains("await ") )
            out += "JS: await работает только внутри async-функции"
        if (Regex("""\.length\s*\(""").containsMatchIn(cur))
            out += "JS: length — это свойство, скобки не нужны (arr.length)"
        if (Regex("""getElementByID|getelementbyid|queryselector\(|ConsoleLog|console\.Log""").containsMatchIn(cur))
            out += "JS: проверь регистр: getElementById, querySelector, console.log"
        if (Regex("""\bif\s*\(.*[^=!<>]=[^=].*\)""").containsMatchIn(cur))
            out += "JS: в условии if нужно «===», а не «=»"
        if (cur.startsWith("var "))
            out += "JS: вместо var лучше let или const"
    }

    private fun htmlHints(code: String, out: MutableList<String>) {
        val low = code.lowercase()
        if (low.isNotBlank() && !low.contains("<!doctype")) out += "HTML: добавь <!DOCTYPE html> в начало"
        if (low.contains("<html") && !low.contains("</html>")) out += "HTML: не закрыт тег </html>"
        if (low.contains("<body") && !low.contains("</body>")) out += "HTML: не закрыт тег </body>"
        if (low.contains("<head") && !low.contains("<title")) out += "HTML: в <head> не хватает <title>"
        if (low.contains("<script") && !low.contains("</script>")) out += "HTML: не закрыт </script>"
    }

    private fun cppHints(cur: String, code: String, out: MutableList<String>) {
        if (cur.contains("cout") && !code.contains("#include <iostream>"))
            out += "C++: для cout нужен #include <iostream>"
        if (cur.contains("string ") && !code.contains("#include <string>") && !code.contains("<iostream>"))
            out += "C++: для string нужен #include <string>"
        if (cur.startsWith("int main") && !code.contains("return"))
            out += "C++: main обычно завершают return 0;"
        if (cur.isNotEmpty() && !cur.endsWith(";") && !cur.endsWith("{") && !cur.endsWith("}") &&
            !cur.startsWith("#") && !cur.startsWith("//") && !cur.endsWith(")") && !cur.endsWith(",") && cur.contains("="))
            out += "C++: не хватает «;» в конце"
        if (Regex("""\bvector\s*<""").containsMatchIn(cur) && !code.contains("#include <vector>"))
            out += "C++: для vector нужен #include <vector>"
        if (Regex("""\b(sort|reverse|find|max|min)\s*\(""").containsMatchIn(cur) && !code.contains("#include <algorithm>"))
            out += "C++: для sort, find, max, min нужен #include <algorithm>"
        if (Regex("""\bcin\b""").containsMatchIn(cur) && !code.contains("#include <iostream>"))
            out += "C++: для cin нужен #include <iostream>"
        if (cur.contains("endl") && !code.contains("<iostream>"))
            out += "C++: для endl нужен #include <iostream>"
        if (Regex("""\bif\s*\(.*[^=!<>]=[^=].*\)""").containsMatchIn(cur))
            out += "C++: в условии if нужно «==», а не «=»"
        if (Regex("""\b(cout|cin|string|vector)\b""").containsMatchIn(cur) && !code.contains("using namespace std") && !cur.contains("std::") && !cur.startsWith("#"))
            out += "C++: добавь std:: перед именем или using namespace std;"
    }

    private fun csHints(cur: String, code: String, out: MutableList<String>) {
        if (cur.startsWith("Console.") && !cur.endsWith(";"))
            out += "C#: не хватает «;» в конце"
        if (cur.startsWith("class ") && !cur.contains("{"))
            out += "C#: после class нужен блок { }"
        if (cur.contains("await ") )
            out += "C#: await работает только в async-методе (Task)"
        if (Regex("""\b(List|Dictionary)\s*<""").containsMatchIn(cur) && !code.contains("using System.Collections.Generic") && !code.contains("ImplicitUsings"))
            out += "C#: для List и Dictionary нужен using System.Collections.Generic;"
        if (Regex("""\.(Where|Select|OrderBy|Any|Sum)\s*\(""").containsMatchIn(cur) && !code.contains("using System.Linq"))
            out += "C#: для LINQ нужен using System.Linq;"
        if (Regex("""\bif\s*\(.*[^=!<>]=[^=].*\)""").containsMatchIn(cur))
            out += "C#: в условии if нужно «==», а не «=»"
    }
}
