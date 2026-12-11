// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yfeeeee.yfeecode.CodeEditor
import dev.yfeeeee.yfeecode.DevKeyboard
import dev.yfeeeee.yfeecode.EditorState
import dev.yfeeeee.yfeecode.Lang
import java.io.File

enum class AiAction(val label: String) {
    EXPLAIN("Объяснить код"),
    FIX("Исправить ошибки"),
    COMPLETE("Дописать код у курсора"),
    OPTIMIZE("Оптимизировать и упростить"),
    COMMENT("Добавить комментарии"),
    TESTS("Написать тесты"),
    ASK("Спросить про код (чат)"),
    GENERATE("Сгенерировать по описанию"),
    GENERATE_PARTS("Большой файл по частям (Python)")
}

/** Предложение ИИ: заменить [start, end) на [text] (для вставки start == end). */
class Proposal(
    val title: String,
    val text: String,
    val start: Int,
    val end: Int,
    /** Что стояло в [start, end) на момент запроса. */
    val original: String,
    /** Текст редактора на момент запроса. */
    val base: String,
    val note: String? = null,
    val warning: String? = null,
    /** Ответ оборван (упёрлись в лимит токенов): замену нельзя принимать без явного подтверждения. */
    val truncated: Boolean = false,
    /** Результат дописывается в конец файла (только тесты): при изменённом тексте место ищется как конец файла. */
    val appendToEnd: Boolean = false
)

/**
 * Состояние действий ИИ для одного открытого файла. Любая ошибка ИИ остаётся внутри (message), редактор не страдает.
 * Developer: @yfeeeee
 */
class AiActionHost(val state: EditorState) {
    var menuOpen by mutableStateOf(false)
    var describeOpen by mutableStateOf(false)
    /** @yfeeeee: диалог описания открыт для режима «по частям». */
    var describeParts by mutableStateOf(false)
    var busy by mutableStateOf<String?>(null)
    var proposal by mutableStateOf<Proposal?>(null)
    var message by mutableStateOf<String?>(null)
    var explainOpen by mutableStateOf(false)
    var explainTitle by mutableStateOf("")
    var explainText by mutableStateOf("")

    private fun scope(): Triple<Int, Int, String> =
        if (state.hasSel) Triple(state.selStart, state.selEnd, state.selectedText) else Triple(0, state.text.length, state.text)

    /** Запуск действия. [error] — известная ошибка (например, от проверки синтаксиса), [openChat] — переход в чат. */
    fun run(ctx: Context, action: AiAction, error: String?, openChat: () -> Unit) {
        try {
            message = null
            if (busy != null || AiEngine.generating) { message = "Помощник занят, подожди или нажми «Стоп»."; return }
            val lang = state.lang
            val base = state.text
            val (s, e, code) = scope()
            val what = if (state.hasSel) "выделение" else "весь файл"
            val nCtx = AiEngine.ctxFor(ctx)
            when (action) {
                AiAction.ASK -> {
                    AiChat.attach = true
                    if (state.hasSel) AiChat.draft = "Про этот фрагмент:\n```" + Prompts.tag(lang) + "\n" + code.trimEnd('\n') + "\n```\n"
                    openChat()
                }
                AiAction.EXPLAIN -> {
                    if (code.isBlank()) { message = "Нечего объяснять: файл пуст."; return }
                    explainTitle = "Объяснение ($what)"; explainText = ""; explainOpen = true
                    busy = "Объясняю…"
                    // код не заменяется: слишком длинный просто подрезается под окно контекста (начало и конец)
                    val explainChars = Prompts.explainChars(nCtx)
                    AiEngine.chat(ctx, Prompts.explain(lang, code, explainChars, nCtx), Prompts.EXPLAIN) { r ->
                        busy = null
                        if (!r.ok) { explainOpen = false; message = r.error } else { explainText = r.text }
                    }
                }
                AiAction.COMPLETE -> {
                    val pos = if (state.hasSel) state.selStart else state.cursor
                    busy = "Дописываю…"
                    AiEngine.complete(ctx, base.substring(0, pos), base.substring(pos)) { r ->
                        busy = null
                        if (!r.ok) { message = r.error }
                        else if (r.cancelled && r.text.isBlank()) { message = null }
                        else if (r.text.isBlank()) { message = "Модель не предложила продолжение здесь." }
                        else { proposal = Proposal("Дописать код", r.text, pos, pos, "", base) }
                    }
                }
                AiAction.FIX, AiAction.OPTIMIZE, AiAction.COMMENT -> {
                    if (code.isBlank()) { message = "Нечего менять: файл пуст."; return }
                    val maxEdit = Prompts.editMaxChars(nCtx)
                    // номер строки в ошибке относится ко всему файлу: с выделением он только запутает модель
                    val errText = if (action == AiAction.FIX && !state.hasSel) error?.take(200) else null
                    if (code.length + (errText?.length ?: 0) > maxEdit) {
                        message = "Кода слишком много для правки целиком (${code.length} символов, максимум $maxEdit для этой модели). Выдели нужный фрагмент."
                        return
                    }
                    val (msgs, title, busyText) = when (action) {
                        AiAction.FIX -> Triple(Prompts.fix(lang, code, errText, nCtx), "Исправления ($what)", "Ищу ошибки…")
                        AiAction.OPTIMIZE -> Triple(Prompts.optimize(lang, code, nCtx), "Оптимизация ($what)", "Оптимизирую…")
                        else -> Triple(Prompts.comment(lang, code, nCtx), "Комментарии ($what)", "Пишу комментарии…")
                    }
                    busy = busyText
                    AiEngine.chat(ctx, msgs, Prompts.EDIT, strict = true) { r ->
                        busy = null
                        finishEdit(r, title, s, e, code, base)
                    }
                }
                AiAction.TESTS -> {
                    if (code.isBlank()) { message = "Нечего тестировать: файл пуст."; return }
                    if (code.length > Prompts.testsMaxChars(nCtx)) { message = "Кода слишком много для тестов на этой модели. Выдели нужный фрагмент."; return }
                    busy = "Пишу тесты…"
                    AiEngine.chat(ctx, Prompts.tests(lang, code, nCtx), Prompts.EDIT, strict = true) { r ->
                        busy = null
                        // тесты добавляются в конец файла, а не заменяют код
                        finishEdit(r, "Тесты ($what)", base.length, base.length, "", base, prefix = "\n\n", appendToEnd = true)
                    }
                }
                AiAction.GENERATE -> { describeParts = false; describeOpen = true }
                AiAction.GENERATE_PARTS -> { describeParts = true; describeOpen = true }
            }
        } catch (t: Throwable) {
            busy = null
            message = "Не удалось запустить ИИ: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    /** Генерация по описанию: пустой файл заполняется целиком, иначе код вставляется у курсора. */
    fun generate(ctx: Context, description: String) {
        try {
            describeOpen = false
            message = null
            if (busy != null || AiEngine.generating) { message = "Помощник занят, подожди или нажми «Стоп»."; return }
            val base = state.text
            val empty = base.isBlank()
            val pos = if (state.hasSel) state.selStart else state.cursor
            val end = if (state.hasSel) state.selEnd else pos
            busy = "Генерирую…"
            // в непустой файл вставляется фрагмент без обвязки документа
            val msgs = Prompts.generate(description, state.lang, fragment = !empty, nCtx = AiEngine.ctxFor(ctx))
            val lang = state.lang
            fun deliver(r: AiResult) {
                // пустой/пробельный файл заменяется целиком: original пустой, чтобы accept не искал пробелы в тексте
                if (empty) finishEdit(r, "Новый файл по описанию", 0, base.length, "", base)
                else finishEdit(r, "Вставка по описанию", pos, end, base.substring(pos, end), base)
            }
            // @yfeeeee: самопроверка — для целого файла на Python настоящий compile(); при ошибке один раз просим модель исправить
            fun run(m: List<Pair<String, String>>, repairsLeft: Int) {
                AiEngine.chat(ctx, m, Prompts.PAGE) { r ->
                    val err = if (empty && lang == Lang.PYTHON && r.ok && !r.cancelled && !r.truncated && repairsLeft > 0) syntaxError(AiLogic.extractEdit(r.text)) else null
                    if (err == null) { busy = null; deliver(r); return@chat }
                    busy = "Нашёл ошибку, исправляю…"
                    val fixMsgs = m + listOf(
                        "assistant" to r.text,
                        "user" to ("В коде синтаксическая ошибка: " + err + ". Исправь и верни весь файл целиком одним блоком кода, без пояснений.")
                    )
                    if (!AiLogic.fits(fixMsgs.takeLast(3), AiEngine.promptBudget(Prompts.forCtx(Prompts.PAGE, AiEngine.ctxFor(ctx)), ctx))) { busy = null; deliver(r); return@chat }
                    run(fixMsgs, repairsLeft - 1)
                }
            }
            run(msgs, 1)
        } catch (t: Throwable) {
            busy = null
            message = "Не удалось запустить ИИ: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    /**
     * @yfeeeee: большой файл по частям. Модель на 1.5B не вывозит целый файл за один ответ (лимит токенов),
     * поэтому: 1) короткий план (3–6 частей), 2) каждая часть отдельным запросом с планом и сигнатурами уже написанного,
     * 3) сборка и настоящая проверка синтаксиса Python.
     */
    fun generateByParts(ctx: Context, description: String) {
        try {
            describeOpen = false
            describeParts = false
            message = null
            if (busy != null || AiEngine.generating) { message = "Помощник занят, подожди или нажми «Стоп»."; return }
            if (state.lang != Lang.PYTHON || state.text.isNotBlank()) { message = "Режим «по частям» работает для пустого файла на Python."; return }
            val base = state.text
            busy = "Составляю план…"
            val sys = "system" to Prompts.systemFor(description, Lang.PYTHON, false, 900, force = true)
            val planAsk = "Задача: " + description + "\n\nСоставь план одного Python-файла из 3–6 частей. Каждая часть одной строкой в виде «имя: что делает» " +
                "(имя функции или класса). Только список, без кода и пояснений."
            AiEngine.chat(ctx, listOf(sys, "user" to planAsk), Prompts.CHAT) { pr ->
                if (!pr.ok || pr.cancelled) { busy = null; if (!pr.ok) message = pr.error; return@chat }
                val parts = pr.text.lines().map { it.trim().trimStart('-', '*', ' ').replaceFirst(Regex("^\\d+[.)]\\s*"), "") }
                    .filter { it.contains(':') && it.length in 5..200 }.take(6)
                if (parts.size < 2) { busy = null; message = "Не удалось составить план. Попробуй описать задачу подробнее или используй обычную генерацию."; return@chat }
                val plan = parts.joinToString("\n") { "- " + it }
                val acc = StringBuilder()
                fun step(i: Int) {
                    if (i >= parts.size) {
                        busy = null
                        val code = acc.toString().trim('\n')
                        finishEdit(AiResult("```python\n" + code + "\n```", true), "Новый файл по частям", 0, base.length, "", base)
                        val err = syntaxError(code)
                        if (err != null) message = "Файл собран из " + parts.size + " частей, но проверка нашла ошибку: " + err + ". Её можно поправить действием «Исправить ошибки»."
                        return
                    }
                    busy = "Часть " + (i + 1) + " из " + parts.size + ": " + parts[i].substringBefore(':').take(40) + "…"
                    val sigs = acc.lines().filter { it.trimStart().startsWith("def ") || it.trimStart().startsWith("class ") || it.startsWith("import ") || it.startsWith("from ") }
                        .joinToString("\n").take(1200)
                    val last = i == parts.size - 1
                    val ask = "Задача: " + description + "\n\nПлан файла:\n" + plan +
                        (if (sigs.isNotBlank()) "\n\nУже написано (только заголовки):\n" + sigs else "") +
                        "\n\nНапиши ТОЛЬКО часть " + (i + 1) + ": " + parts[i] + ". Не повторяй уже написанное. " +
                        (if (i == 0) "Начни с нужных import. " else "") +
                        (if (last) "В конце добавь блок if __name__ == \"__main__\". " else "Блок if __name__ не пиши. ") +
                        "Выведи ТОЛЬКО один блок кода, без пояснений."
                    AiEngine.chat(ctx, listOf(sys, "user" to ask), Prompts.PAGE) { r ->
                        if (!r.ok || r.cancelled) { busy = null; if (!r.ok) message = r.error; return@chat }
                        val piece = AiLogic.extractEdit(r.text).trim('\n')
                        if (piece.isNotBlank()) { if (acc.isNotEmpty()) acc.append("\n\n"); acc.append(piece) }
                        step(i + 1)
                    }
                }
                step(0)
            }
        } catch (t: Throwable) {
            busy = null
            message = "Не удалось запустить ИИ: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    /** Текст ошибки синтаксиса Python («строка N: …») или null, если код в порядке или проверка недоступна. */
    private fun syntaxError(code: String): String? = try {
        val r = com.chaquo.python.Python.getInstance().getModule("syntax_check").callAttr("check", code).toString()
        if (r.isBlank()) null else if ('|' in r) "строка " + r.substringBefore('|') + ": " + r.substringAfter('|') else r
    } catch (_: Throwable) { null }

    private fun finishEdit(r: AiResult, title: String, s: Int, e: Int, original: String, base: String, prefix: String = "", appendToEnd: Boolean = false) {
        if (!r.ok) { message = r.error; return }
        if (r.cancelled && r.text.isBlank()) return
        val orig = base.substring(s.coerceIn(0, base.length), e.coerceIn(0, base.length))
        val code = AiLogic.extractEdit(r.text, orig)
        if (code.isBlank()) { message = "Модель не вернула код. Попробуй ещё раз или выдели фрагмент поменьше."; return }
        if (prefix.isEmpty() && code.trim() == orig.trim()) { message = "Изменений не нашлось: код уже выглядит правильным."; return }
        val note = AiLogic.afterCode(r.text).takeIf { it.isNotBlank() }?.take(300)
        val warn = if (r.truncated || r.cancelled || AiLogic.bracketBalance(code) != 0 && AiLogic.bracketBalance(orig) == 0)
            "Ответ мог оборваться или скобки не сошлись. Проверь код перед тем, как принять." else null
        val warnText = if (r.truncated && orig.isNotEmpty()) "Ответ оборван: замена может испортить код." else warn
        proposal = Proposal(title, prefix + code, s, e, original, base, note, warnText, truncated = r.truncated, appendToEnd = appendToEnd)
    }

    /** Принять: один шаг undo через replaceAll. */
    fun accept() {
        val p = proposal ?: return
        try {
            val t = state.text
            var s = p.start
            var e = p.end
            if (t != p.base) {
                // текст менялся, пока шла генерация: ищем прежнее место
                if (p.original.isNotEmpty()) {
                    val from = p.start.coerceIn(0, t.length)
                    val i = if (t.startsWith(p.original, from)) from else {
                        // ближайшее к прежнему месту вхождение: до него (lastIndexOf) или после (indexOf)
                        val before = t.lastIndexOf(p.original, from)
                        val after = t.indexOf(p.original, from)
                        when {
                            before < 0 && after < 0 -> -1
                            before < 0 -> after
                            after < 0 -> before
                            from - before < after - from -> before
                            after - from < from - before -> after
                            else -> -2
                        }
                    }
                    if (i == -2) { message = "Такой фрагмент встречается в файле в нескольких местах, не понятно, где менять. Запусти действие ещё раз."; proposal = null; return }
                    if (i < 0) { message = "Код изменился, пока ИИ думал. Запусти действие ещё раз."; proposal = null; return }
                    s = i; e = i + p.original.length
                } else if (p.appendToEnd) { s = t.length; e = t.length } // дописывание в конец (тесты)
                else if (p.start == 0 && p.end == p.base.length && p.base.isBlank()) { // был пустой файл
                    if (t.isBlank()) { s = 0; e = t.length } else { s = state.cursor; e = s }
                } else { s = state.cursor; e = s } // вставка у курсора
            }
            s = s.coerceIn(0, t.length); e = e.coerceIn(s, t.length)
            val nt = t.substring(0, s) + p.text + t.substring(e)
            state.replaceAll(nt)
            state.clearSel()
            state.moveTo(s + p.text.length)
            proposal = null
        } catch (t: Throwable) {
            message = "Не удалось применить результат: " + (t.message ?: t.javaClass.simpleName)
            proposal = null
        }
    }

    fun reject() { proposal = null }

    fun stop() { AiEngine.cancel() }
}

object AiActions {
    // Хост жёстко ссылается на state, поэтому WeakHashMap здесь не очистился бы: удаляем явно через forget().
    private val hosts = HashMap<EditorState, AiActionHost>()

    /** Хост действий ИИ для файла (создаётся один раз и живёт, пока открыта вкладка; закрывая вкладку, вызови [forget]). */
    fun host(state: EditorState): AiActionHost = hosts.getOrPut(state) { AiActionHost(state) }

    /** Вкладка закрыта: убирает хост из реестра (и останавливает его генерацию, если она ещё идёт). */
    fun forget(state: EditorState) {
        val h = hosts.remove(state) ?: return
        try { if (h.busy != null && AiEngine.generating) AiEngine.cancel() } catch (_: Throwable) { }
        h.proposal = null
    }

    /** Вставка кода в позицию курсора (или вместо выделения) за один шаг undo. Для кнопки чата «Вставить в редактор». */
    fun insertAtCursor(state: EditorState, code: String) {
        try {
            val t = state.text
            val s = if (state.hasSel) state.selStart else state.cursor
            val e = if (state.hasSel) state.selEnd else s
            state.replaceAll(t.substring(0, s) + code + t.substring(e))
            state.clearSel()
            state.moveTo(s + code.length)
        } catch (_: Throwable) { }
    }
}

/**
 * Интерфейс действий ИИ внутри редактора: меню, окно «Объяснить», запрос описания и нижняя панель
 * (прогресс, предложение с «Принять»/«Отклонить», сообщения об ошибках). Developer: @yfeeeee
 */
@Composable
fun AiEditorUi(host: AiActionHost, syntaxError: String?, onOpenChat: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current

    if (host.menuOpen) AlertDialog(
        onDismissRequest = { host.menuOpen = false },
        confirmButton = { TextButton(onClick = { host.menuOpen = false }) { Text("Закрыть") } },
        title = { Text("ИИ-помощник") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val st = host.state
                Text(
                    "Область: " + (if (st.hasSel) "выделение (${st.selectedText.length} симв.)" else "весь файл") +
                        "\nМодель работает на телефоне, без интернета.",
                    color = Color(0xFFA87F81), fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp)
                )
                AiAction.values().forEach { a ->
                    TextButton(onClick = { host.menuOpen = false; host.run(ctx, a, syntaxError, onOpenChat) }) {
                        Text(a.label, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    )

    if (host.describeOpen) DescribeDialog(
        onCancel = { host.describeOpen = false },
        onOk = { if (host.describeParts) host.generateByParts(ctx, it) else host.generate(ctx, it) }
    )

    if (host.explainOpen) AlertDialog(
        onDismissRequest = { host.explainOpen = false },
        confirmButton = {
            Row {
                if (host.explainText.isNotBlank()) TextButton(onClick = { clip.setText(AnnotatedString(host.explainText)) }) { Text("Копировать") }
                // «Стоп» только для своей генерации: чужую (например, из чата) не трогаем
                TextButton(onClick = { if (host.busy != null) host.stop(); host.explainOpen = false }) { Text(if (host.busy != null) "Стоп" else "Закрыть") }
            }
        },
        title = { Text(host.explainTitle) },
        text = {
            val shown = if (AiEngine.generating && host.busy != null) AiEngine.partial else host.explainText
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (shown.isBlank()) Text(if (host.busy != null) "Думаю…" else "Пусто", color = Color(0xFFA87F81))
                else AiMarkdown(shown, streaming = host.busy != null, onCopy = { clip.setText(AnnotatedString(it)) }, onInsert = null)
            }
        }
    )

    // нижняя панель
    val busy = host.busy
    val p = host.proposal
    val msg = host.message
    if ((busy != null && !host.explainOpen) || (busy == null && AiEngine.generating)) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF331817)).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✨ " + (if (AiEngine.statusText.isNotEmpty()) AiEngine.statusText else busy ?: "Помощник занят другим запросом…"), color = Color(0xFFE3B341), fontSize = 12.sp, modifier = Modifier.weight(1f))
                if (busy != null) Button(
                    onClick = { host.stop() }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.Black)
                ) { Text("Стоп", fontSize = 12.sp) }
            }
            val tail = if (busy != null) AiEngine.partial.lines().takeLast(4).joinToString("\n") else ""
            if (tail.isNotBlank()) Text(tail, color = Color(0xFFA87F81), fontFamily = FontFamily.Monospace, fontSize = 11.sp, maxLines = 4, modifier = Modifier.padding(top = 4.dp))
        }
    } else if (p != null) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF240B0B)).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text("✨ " + p.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            if (p.note != null) Text(p.note, color = Color(0xFFF7DDDE), fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            if (p.warning != null) Text("⚠ " + p.warning, color = Color(0xFFE3B341), fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            Box(Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(max = 140.dp).background(Color(0xFF120606), RoundedCornerShape(8.dp))) {
                Text(
                    p.text, color = Color(0xFF4ADE80), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp,
                    modifier = Modifier.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(8.dp)
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.truncated && p.original.isNotEmpty()) {
                    // оборванный ответ заменил бы код половиной: только явное подтверждение
                    OutlinedButton(onClick = { clip.setText(AnnotatedString(p.text)) }) { Text("Копировать", fontSize = 12.sp) }
                    Button(
                        onClick = { host.accept() }, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.Black)
                    ) { Text("Принять всё равно", fontSize = 12.sp) }
                } else Button(
                    onClick = { host.accept() }, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4ADE80), contentColor = Color.Black)
                ) { Text("Принять") }
                Button(
                    onClick = { host.reject() }, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.Black)
                ) { Text("Отклонить") }
            }
        }
    } else if (msg != null) {
        Row(Modifier.fillMaxWidth().background(Color(0x33F87171)).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(msg, color = Color(0xFFF87171), fontSize = 12.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
            if (msg.contains("скачана") || msg.contains("выключен") || msg.contains("библиотека")) TextButton(onClick = { host.message = null; onOpenChat() }) { Text("Вкладка ИИ", fontSize = 12.sp) }
            TextButton(onClick = { host.message = null }) { Text("✕", color = Color(0xFFA87F81)) }
        }
    }
}

/** Многострочный ввод описания для «Сгенерировать» (встроенная клавиатура, как в чате). Developer: @yfeeeee */
@Composable
private fun DescribeDialog(onOk: (String) -> Unit, onCancel: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val input = remember { EditorState(File(ctx.applicationContext.cacheDir, "ai_describe.txt"), "", autoTag = false).also { it.autoFix = false } }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF240B0B)).padding(8.dp)) {
            Text("Опиши, что создать (страница, скрипт, бот)", color = Color.White, modifier = Modifier.padding(8.dp))
            Box(Modifier.fillMaxWidth().height(130.dp)) {
                CodeEditor(input, Modifier.fillMaxSize())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCancel) { Text("Отмена", color = Color(0xFFEF4444)) }
                TextButton(onClick = { val t = input.text.trim(); if (t.isNotEmpty()) onOk(t) }) { Text("Создать", color = Color(0xFF4ADE80)) }
            }
            DevKeyboard(
                onText = { t -> input.insert(t) },
                onCmd = { c -> aiInputCmd(input, c) { clip.getText()?.text } }
            )
        }
    }
}
