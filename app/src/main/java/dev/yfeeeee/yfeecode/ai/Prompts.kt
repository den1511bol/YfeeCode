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

    val SYSTEM: String = """
Ты — ИИ-помощник по программированию внутри мобильного редактора кода YfeeCode (автор: @yfeeeee).
Специализация: веб-кодинг (HTML, CSS, JavaScript), Python, Telegram-боты (aiogram 3, pyTelegramBotAPI, pyrogram) и модули для Heroku/Hikka (from .. import loader, utils; @loader.tds; class MyMod(loader.Module); @loader.command()).
Правила:
- Отвечай по-русски, коротко и по делу, без воды и извинений.
- Код всегда в блоках с языком: ```python, ```html, ```js.
- Пиши полный, сразу запускаемый код с нужными import. Не обрывай код на середине.
- Не выдумывай функции и API. Если не уверен, скажи об этом одной фразой.
- Не пиши токены и ключи в код: бери их из переменных окружения.
- Если просят изменить код, выдай только блок с готовым кодом файла, без пояснений.
""".trim()

    /** Правила для задач «правки»: только код. */
    private const val CODE_ONLY =
        "Выведи ТОЛЬКО один блок кода с полным результатом. Без пояснений до и после блока."

    val CHAT: GenSpec = GenSpec(maxTokens = 640, temperature = 0.3f)
    val EDIT: GenSpec = GenSpec(maxTokens = 1024, temperature = 0.1f, topP = 0.85f, topK = 30, repeatPenalty = 1.03f)
    val EXPLAIN: GenSpec = GenSpec(maxTokens = 512, temperature = 0.2f)
    val PAGE: GenSpec = GenSpec(maxTokens = 1400, temperature = 0.25f, repeatPenalty = 1.03f)
    val FIM: GenSpec = GenSpec(maxTokens = 128, temperature = 0.15f, topP = 0.9f, topK = 20, repeatPenalty = 1.0f)

    const val FIM_MAX_PREFIX = 1500
    const val FIM_MAX_SUFFIX = 500
    /** Максимум символов кода, которые кладём в один запрос на правку/объяснение. */
    const val MAX_CODE_CHARS = 5000
    /** Правки целиком (замена выделения или файла) разрешены только для кода короче этого: ответ должен уместиться в лимит токенов. */
    const val EDIT_MAX_CHARS = 3500

    val FIM_STOPS: List<String> = listOf("<|endoftext|>", "<|fim_pad|>", "<|file_sep|>", "<|im_end|>")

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

    fun explain(lang: Lang, code: String): List<Pair<String, String>> = listOf(
        sys(SYSTEM),
        usr("Объясни, что делает этот код. Сначала одной фразой суть, затем по шагам, коротко. Укажи возможные проблемы, если они есть.\n\n" + fenced(lang, limitCode(code)))
    )

    fun fix(lang: Lang, code: String, error: String? = null): List<Pair<String, String>> {
        val err = if (!error.isNullOrBlank()) "\nИзвестная ошибка: $error\n" else "\n"
        return listOf(
            sys(SYSTEM),
            usr(
                "Найди и исправь ошибки в коде (синтаксис, логика, забытые import, неверные имена).$err" +
                    "Выведи сначала блок с полным исправленным кодом, затем одной строкой «Причины: …» через точку с запятой. Больше ничего не пиши.\n\n" +
                    fenced(lang, limitCode(code))
            )
        )
    }

    fun optimize(lang: Lang, code: String): List<Pair<String, String>> = listOf(
        sys(SYSTEM),
        usr("Упрости и оптимизируй код, не меняя его поведения. Сохрани имена публичных функций. $CODE_ONLY\n\n" + fenced(lang, limitCode(code)))
    )

    fun comment(lang: Lang, code: String): List<Pair<String, String>> = listOf(
        sys(SYSTEM),
        usr("Добавь короткие понятные комментарии на русском к этому коду. Сам код не меняй. $CODE_ONLY\n\n" + fenced(lang, limitCode(code)))
    )

    fun tests(lang: Lang, code: String): List<Pair<String, String>> {
        val how = when (lang) {
            Lang.PYTHON -> "Используй pytest или unittest."
            Lang.JS -> "Используй простые проверки через console.assert, без внешних библиотек."
            else -> "Используй стандартные средства языка."
        }
        return listOf(
            sys(SYSTEM),
            usr("Напиши тесты для этого кода. $how Покрой обычные и граничные случаи. $CODE_ONLY\n\n" + fenced(lang, limitCode(code)))
        )
    }

    /** Генерация страницы или скрипта по описанию. */
    fun generate(description: String, lang: Lang): List<Pair<String, String>> {
        val what = when (lang) {
            Lang.HTML, Lang.CSS, Lang.JS, Lang.TEXT -> "единый HTML-файл: разметка, CSS в <style> и JavaScript в <script>, адаптивная вёрстка для телефона (meta viewport), красивый современный вид, без внешних зависимостей и CDN"
            Lang.PYTHON -> "один Python-файл, полностью готовый к запуску, с блоком if __name__ == \"__main__\" там, где это уместно; токены и ключи только из os.environ"
            else -> "один файл на этом языке, полностью готовый к запуску"
        }
        return listOf(
            sys(SYSTEM),
            usr("Задача: $description\n\nСделай $what. $CODE_ONLY")
        )
    }

    /** Системное сообщение с приложенным файлом для вопросов в чате. */
    fun withFileContext(name: String, lang: Lang, code: String, maxChars: Int = 4500): String =
        SYSTEM + "\n\nПользователь открыл файл «" + name + "». Отвечай с учётом его содержимого:\n" + fenced(lang, limitCode(code, maxChars))

    /** Шаблон быстрых подсказок чата. */
    fun quickAsk(kind: String): String = when (kind) {
        "explain" -> "Объясни, что делает код из открытого файла."
        "fix" -> "Найди ошибки в коде из открытого файла и покажи исправленный код."
        "page" -> "Сделай страницу: "
        "bot" -> "Напиши Telegram-бота на aiogram 3: "
        else -> ""
    }

    /** FIM-промпт Qwen: префикс ограничен последними символами, суффикс первыми. */
    fun fim(prefix: String, suffix: String): String {
        val p = if (prefix.length > FIM_MAX_PREFIX) prefix.substring(prefix.length - FIM_MAX_PREFIX) else prefix
        val s = if (suffix.length > FIM_MAX_SUFFIX) suffix.substring(0, FIM_MAX_SUFFIX) else suffix
        return "<|fim_prefix|>" + p + "<|fim_suffix|>" + s + "<|fim_middle|>"
    }
}
