// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

/** Часть ответа модели: обычный текст или блок кода. [closed] = false для блока, который ещё стримится. */
sealed class Segment {
    data class Text(val text: String) : Segment()
    data class Code(val lang: String, val code: String, val closed: Boolean) : Segment()
}

/** Чистая логика помощника: разбор markdown, подрезка истории, эвристики. Без Android и Compose. */
object AiLogic {
    private val FENCE = Regex("^\\s{0,3}(`{3,})\\s*([A-Za-z0-9_+#.-]*)\\s*$")

    /** Разбор ответа на текст и код. Незакрытый блок (во время стриминга) возвращается с closed = false. */
    fun parse(src: String): List<Segment> {
        val out = ArrayList<Segment>()
        val text = StringBuilder()
        val code = StringBuilder()
        var inCode = false
        var lang = ""
        var fenceLen = 3
        var firstCodeLine = true
        fun flushText() {
            val t = text.toString().trim('\n')
            if (t.isNotBlank()) out.add(Segment.Text(t))
            text.setLength(0)
        }
        val lines = src.replace("\r\n", "\n").split('\n')
        for ((i, line) in lines.withIndex()) {
            val m = FENCE.matchEntire(line)
            if (!inCode) {
                if (m != null) {
                    flushText()
                    inCode = true; lang = m.groupValues[2]; fenceLen = m.groupValues[1].length
                    code.setLength(0); firstCodeLine = true
                } else {
                    if (i > 0 || text.isNotEmpty()) text.append('\n')
                    text.append(line)
                }
            } else {
                if (m != null && m.groupValues[2].isEmpty() && m.groupValues[1].length >= fenceLen) {
                    out.add(Segment.Code(lang, code.toString(), true))
                    inCode = false; code.setLength(0)
                } else {
                    if (!firstCodeLine) code.append('\n')
                    code.append(line); firstCodeLine = false
                }
            }
        }
        if (inCode) out.add(Segment.Code(lang, code.toString(), false)) else flushText()
        return out
    }

    /**
     * Склейка продолжения с уже написанным: если модель повторила хвост написанного, повтор отрезается.
     * Если у [acc] остался открытый блок кода, а продолжение начинается с ограждения, оно убирается.
     */
    fun joinContinuation(acc: String, next: String): String {
        var t = next
        if (parse(acc).lastOrNull().let { it is Segment.Code && !it.closed }) {
            val first = t.trimStart().lines().firstOrNull().orEmpty()
            if (first.trimStart().startsWith("```")) t = t.trimStart().lines().drop(1).joinToString("\n")
        }
        val tail = acc.takeLast(120)
        var k = minOf(tail.length, t.length)
        while (k >= 12) {
            if (t.startsWith(tail.takeLast(k))) { t = t.substring(k); break }
            k--
        }
        return t
    }

    /** Первый блок кода (закрытый или оборванный по лимиту), либо null. */
    fun firstCode(src: String): String? =
        parse(src).firstOrNull { it is Segment.Code && it.code.isNotBlank() }?.let { (it as Segment.Code).code }

    /** Для задач «правки»: код из первого блока; если ограждений нет, сам ответ без лишних пробелов. */
    fun extractEdit(src: String, original: String = ""): String {
        val c = firstCode(src)
        val raw = if (c != null) c.trimEnd('\n') else stripFences(src).trim('\n')
        return restoreShape(raw, original)
    }

    private fun indentOf(line: String): Int = line.length - line.trimStart(' ', '\t').length

    /**
     * Возвращает результату «форму» оригинала: общий отступ (если оригинал начинался с отступа, а модель его срезала)
     * и завершающий перевод строки.
     */
    fun restoreShape(result: String, original: String): String {
        if (original.isBlank() || result.isBlank()) return result
        var r = result
        val oLines = original.split('\n').filter { it.isNotBlank() }
        val rLines = r.split('\n').filter { it.isNotBlank() }
        val firstIndent = indentOf(oLines.first())
        val oCommon = oLines.minOf { indentOf(it) }
        val rCommon = rLines.minOf { indentOf(it) }
        if (firstIndent > 0 && oCommon > rCommon && indentOf(rLines.first()) < firstIndent) {
            val unit = oLines.first().substring(0, firstIndent).take(oCommon - rCommon)
            r = r.split('\n').joinToString("\n") { if (it.isBlank()) it else unit + it }
        }
        if (original.endsWith("\n") && !r.endsWith("\n")) r += "\n"
        return r
    }

    /** Убирает строки-ограждения ``` (на случай если модель оставила их без блока). */
    fun stripFences(src: String): String =
        src.replace("\r\n", "\n").split('\n').filterNot { FENCE.matches(it) }.joinToString("\n")

    /** Остаток после первого блока кода: короткие пояснения (например, «Причины: …»). */
    fun afterCode(src: String): String {
        val segs = parse(src)
        val i = segs.indexOfFirst { it is Segment.Code }
        if (i < 0) return ""
        return segs.drop(i + 1).filterIsInstance<Segment.Text>().joinToString("\n") { it.text }.trim()
    }

    /** Оценка числа токенов по символам: примерно 3 символа на токен для кода и кириллицы. */
    fun estimateTokens(s: String): Int = (s.length + 2) / 3 + 4

    /** Оценка токенов всего запроса (с небольшой надбавкой на разметку каждого сообщения). */
    fun promptTokens(messages: List<Pair<String, String>>): Int = messages.sumOf { estimateTokens(it.second) + 4 }

    /** Влезает ли запрос целиком в [budgetTokens] (для задач правок, где резать код нельзя). */
    fun fits(messages: List<Pair<String, String>>, budgetTokens: Int): Boolean = promptTokens(messages) <= budgetTokens

    /**
     * Подрезка истории под бюджет токенов. Первое сообщение system и последнее сообщение сохраняются всегда;
     * из середины выкидываются самые старые сообщения (парами user/assistant, чтобы диалог не терял связность).
     */
    fun trimHistory(messages: List<Pair<String, String>>, budgetTokens: Int): List<Pair<String, String>> {
        if (messages.size <= 1) return messages
        val hasSys = messages[0].first == "system"
        val head = if (hasSys) listOf(messages[0]) else emptyList()
        val body = messages.drop(head.size)
        if (body.isEmpty()) return messages
        val last = body.last()
        var used = head.sumOf { estimateTokens(it.second) } + estimateTokens(last.second)
        val keep = ArrayDeque<Pair<String, String>>()
        for (m in body.dropLast(1).asReversed()) {
            val t = estimateTokens(m.second)
            if (used + t > budgetTokens) break
            used += t
            keep.addFirst(m)
        }
        // диалог должен начинаться с реплики пользователя
        while (keep.isNotEmpty() && keep.first().first != "user") keep.removeFirst()
        return head + keep + last
    }

    /** Если даже один последний запрос не влезает: подрезает текст последнего сообщения (оставляет конец, там суть вопроса). */
    fun fitLast(messages: List<Pair<String, String>>, budgetTokens: Int): List<Pair<String, String>> {
        if (messages.isEmpty()) return messages
        val others = messages.dropLast(1).sumOf { estimateTokens(it.second) }
        val room = budgetTokens - others
        val last = messages.last()
        val maxChars = (room - 4) * 3
        if (maxChars < 200 || last.second.length <= maxChars) return messages
        val cut = "… (начало сообщения пропущено) …\n" + last.second.substring(last.second.length - maxChars)
        return messages.dropLast(1) + (last.first to cut)
    }

    /** Похоже ли, что ответ оборван: упёрлись в лимит токенов, не закрыт блок кода, неполная фраза или скобки не сошлись. */
    fun looksTruncated(response: String, hitLimit: Boolean = false): Boolean {
        val t = response.trimEnd()
        if (t.isEmpty()) return false
        val segs = parse(t)
        val last = segs.lastOrNull()
        if (last is Segment.Code && !last.closed) return true
        if (hitLimit) return true
        val code = segs.filterIsInstance<Segment.Code>()
        for (c in code) if (bracketBalance(c.code) > 0) return true
        if (last is Segment.Text) {
            val e = last.text.trimEnd().lastOrNull() ?: return false
            if (e.isLetterOrDigit() || e == ',' || e == ':' || e == '(' ) return code.isEmpty() && last.text.length > 200
        }
        return false
    }

    /** Сколько скобок осталось открытыми в коде (грубо, строки и комментарии не учитываются). */
    fun bracketBalance(code: String): Int {
        var b = 0
        for (ch in code) when (ch) { '(', '[', '{' -> b++; ')', ']', '}' -> b-- }
        return b
    }

    /** Чистка результата FIM: обрезает по стоп-токенам, убирает ограждения. */
    fun cleanFim(out: String, stops: List<String> = Prompts.FIM_STOPS, suffix: String = "", blankStop: Boolean = false): String {
        var s = out
        for (st in stops) { val i = s.indexOf(st); if (i >= 0) s = s.substring(0, i) }
        if (blankStop) {
            // ответ мог начаться с ограждения (```python): снимаем открывающую строку, обрываем на следующем ограждении
            val lead0 = s.indexOfFirst { !it.isWhitespace() }
            if (lead0 >= 0 && s.startsWith("```", lead0)) {
                val nl = s.indexOf('\n', lead0)
                s = if (nl < 0) "" else s.substring(nl + 1)
            }
            val f = s.indexOf("```")
            if (f >= 0) s = s.substring(0, f).trimEnd('\n', '\r')
            // пустая строка обрывает вставку, но не ведущие переводы строк самой вставки
            val lead = s.indexOfFirst { it != '\n' && it != '\r' }.let { if (it < 0) s.length else it }
            val i = s.indexOf("\n\n", lead)
            if (i >= 0) s = s.substring(0, i)
        }
        if (s.contains("```")) s = stripFences(s)
        // срезаем только пробелы и табы: перевод строки в конце вставки нужен, если дальше идёт текст
        s = s.trimEnd(' ', '\t')
        if (suffix.startsWith("\n") || suffix.startsWith("\r\n")) s = s.trimEnd(' ', '\t', '\n', '\r')
        return s
    }

    /** Похожа ли ошибка ядра на переполнение контекста. */
    fun isContextOverflow(err: String): Boolean {
        val e = err.lowercase()
        return "context" in e || "n_ctx" in e || "overflow" in e || "too long" in e || "kv" in e || "контекст" in e
    }
}
