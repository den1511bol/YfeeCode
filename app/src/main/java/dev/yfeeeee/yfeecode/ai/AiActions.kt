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
import dev.yfeeeee.yfeecode.EditorState
import dev.yfeeeee.yfeecode.Lang
import dev.yfeeeee.yfeecode.NameDialog
import java.util.WeakHashMap

enum class AiAction(val label: String) {
    EXPLAIN("Объяснить код"),
    FIX("Исправить ошибки"),
    COMPLETE("Дописать код у курсора"),
    OPTIMIZE("Оптимизировать и упростить"),
    COMMENT("Добавить комментарии"),
    TESTS("Написать тесты"),
    ASK("Спросить про код (чат)"),
    GENERATE("Сгенерировать по описанию")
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
    val warning: String? = null
)

/**
 * Состояние действий ИИ для одного открытого файла. Любая ошибка ИИ остаётся внутри (message), редактор не страдает.
 * Developer: @yfeeeee
 */
class AiActionHost(val state: EditorState) {
    var menuOpen by mutableStateOf(false)
    var describeOpen by mutableStateOf(false)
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
                    AiEngine.chat(ctx, Prompts.explain(lang, code), Prompts.EXPLAIN) { r ->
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
                    if (code.length > Prompts.EDIT_MAX_CHARS) {
                        message = "Кода слишком много для правки целиком (${code.length} символов, максимум ${Prompts.EDIT_MAX_CHARS}). Выдели нужный фрагмент."
                        return
                    }
                    val (msgs, title, busyText) = when (action) {
                        AiAction.FIX -> Triple(Prompts.fix(lang, code, error), "Исправления ($what)", "Ищу ошибки…")
                        AiAction.OPTIMIZE -> Triple(Prompts.optimize(lang, code), "Оптимизация ($what)", "Оптимизирую…")
                        else -> Triple(Prompts.comment(lang, code), "Комментарии ($what)", "Пишу комментарии…")
                    }
                    busy = busyText
                    AiEngine.chat(ctx, msgs, Prompts.EDIT) { r ->
                        busy = null
                        finishEdit(r, title, s, e, code, base)
                    }
                }
                AiAction.TESTS -> {
                    if (code.isBlank()) { message = "Нечего тестировать: файл пуст."; return }
                    if (code.length > Prompts.MAX_CODE_CHARS) { message = "Кода слишком много для тестов. Выдели нужный фрагмент."; return }
                    busy = "Пишу тесты…"
                    AiEngine.chat(ctx, Prompts.tests(lang, code), Prompts.EDIT) { r ->
                        busy = null
                        // тесты добавляются в конец файла, а не заменяют код
                        finishEdit(r, "Тесты ($what)", base.length, base.length, "", base, prefix = "\n\n")
                    }
                }
                AiAction.GENERATE -> describeOpen = true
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
            AiEngine.chat(ctx, Prompts.generate(description, state.lang), Prompts.PAGE) { r ->
                busy = null
                if (empty) finishEdit(r, "Новый файл по описанию", 0, base.length, "", base)
                else finishEdit(r, "Вставка по описанию", pos, end, base.substring(pos, end), base)
            }
        } catch (t: Throwable) {
            busy = null
            message = "Не удалось запустить ИИ: " + (t.message ?: t.javaClass.simpleName)
        }
    }

    private fun finishEdit(r: AiResult, title: String, s: Int, e: Int, original: String, base: String, prefix: String = "") {
        if (!r.ok) { message = r.error; return }
        if (r.cancelled && r.text.isBlank()) return
        val code = AiLogic.extractEdit(r.text)
        if (code.isBlank()) { message = "Модель не вернула код. Попробуй ещё раз или выдели фрагмент поменьше."; return }
        val orig = base.substring(s.coerceIn(0, base.length), e.coerceIn(0, base.length))
        if (prefix.isEmpty() && code.trim() == orig.trim()) { message = "Изменений не нашлось: код уже выглядит правильным."; return }
        val note = AiLogic.afterCode(r.text).takeIf { it.isNotBlank() }?.take(300)
        val warn = if (r.truncated || r.cancelled || AiLogic.bracketBalance(code) != 0 && AiLogic.bracketBalance(orig) == 0)
            "Ответ мог оборваться или скобки не сошлись. Проверь код перед тем, как принять." else null
        proposal = Proposal(title, prefix + code, s, e, orig, base, note, warn)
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
                    val i = t.indexOf(p.original)
                    if (i < 0) { message = "Код изменился, пока ИИ думал. Запусти действие ещё раз."; proposal = null; return }
                    s = i; e = i + p.original.length
                } else if (p.start != p.base.length) { s = state.cursor; e = s } // вставка у курсора
                else { s = t.length; e = t.length } // дописывание в конец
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
    private val hosts = WeakHashMap<EditorState, AiActionHost>()

    /** Хост действий ИИ для файла (создаётся один раз и живёт, пока открыта вкладка). */
    fun host(state: EditorState): AiActionHost = hosts.getOrPut(state) { AiActionHost(state) }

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

    if (host.describeOpen) NameDialog(
        "Опиши, что создать (страница, скрипт, бот)",
        onCancel = { host.describeOpen = false },
        onOk = { host.generate(ctx, it) }
    )

    if (host.explainOpen) AlertDialog(
        onDismissRequest = { host.explainOpen = false },
        confirmButton = {
            Row {
                if (host.explainText.isNotBlank()) TextButton(onClick = { clip.setText(AnnotatedString(host.explainText)) }) { Text("Копировать") }
                TextButton(onClick = { if (AiEngine.generating) host.stop(); host.explainOpen = false }) { Text(if (AiEngine.generating) "Стоп" else "Закрыть") }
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
    if (busy != null && !host.explainOpen) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF331817)).padding(horizontal = 10.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("✨ " + (if (AiEngine.statusText.isNotEmpty()) AiEngine.statusText else busy), color = Color(0xFFE3B341), fontSize = 12.sp, modifier = Modifier.weight(1f))
                Button(
                    onClick = { host.stop() }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.Black)
                ) { Text("Стоп", fontSize = 12.sp) }
            }
            val tail = AiEngine.partial.lines().takeLast(4).joinToString("\n")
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
                Button(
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
