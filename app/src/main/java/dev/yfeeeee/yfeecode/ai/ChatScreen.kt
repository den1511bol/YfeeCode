// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yfeeeee.yfeecode.Cmd
import dev.yfeeeee.yfeecode.CodeEditor
import dev.yfeeeee.yfeecode.DevKeyboard
import dev.yfeeeee.yfeecode.EditorState
import dev.yfeeeee.yfeecode.Lang
import kotlinx.coroutines.delay

private val BgCard = Color(0xFF240B0B)
private val Accent = Color(0xFFEF4444)
private val Muted = Color(0xFFA87F81)
private val Soft = Color(0xFFF7DDDE)
private val Green = Color(0xFF4ADE80)

/**
 * Экран чата ИИ-помощника. [file] — открытый в редакторе файл (контекст), [onInsert] вставляет код в редактор
 * и возвращает false, если файла нет.
 */
@Composable
fun ChatScreen(file: EditorState?, onInsert: (String) -> Boolean) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val input = remember { AiChat.input(ctx) }
    var showKb by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val msgs = AiChat.messages

    LaunchedEffect(Unit) {
        try { ModelManager.init(ctx) } catch (_: Throwable) { }
        AiEngine.init(ctx)
        while (true) { try { ModelManager.poll(ctx) } catch (_: Throwable) { }; delay(1000) }
    }
    LaunchedEffect(AiChat.draft) {
        val d = AiChat.draft
        if (d != null) { input.replaceAll(d); input.fileEnd(); AiChat.draft = null }
    }
    LaunchedEffect(note) { if (note.isNotEmpty()) { delay(2500); note = "" } }
    val partialLen = AiEngine.partial.length
    LaunchedEffect(msgs.size, partialLen / 40) {
        if (msgs.isNotEmpty()) {
            listState.scrollToItem(msgs.size - 1)
            listState.scrollBy(100000f)
        }
    }

    fun send(text: String): Boolean =
        AiChat.send(ctx, text, file?.file?.name, file?.lang ?: Lang.TEXT, file?.text)
    fun quick(kind: String) {
        when (kind) {
            "explain", "fix" -> {
                if (file == null) { note = "Сначала открой файл во вкладке «Файлы»"; return }
                AiChat.attach = true
                send(Prompts.quickAsk(kind))
            }
            else -> { input.replaceAll(Prompts.quickAsk(kind)); input.fileEnd() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ИИ-помощник", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (AiEngine.statusText.isNotEmpty()) Text(AiEngine.statusText, color = Color(0xFFE3B341), fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
            TextButton(onClick = { AiChat.clear() }, enabled = msgs.isNotEmpty()) { Text("Очистить чат", color = Muted, fontSize = 12.sp) }
        }
        ModelStatusCard()
        UpgradeOfferHost()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (msgs.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
                    Text("Спроси про код", color = Soft, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Помощник работает прямо на телефоне, без интернета. Умеет объяснять и исправлять код, " +
                            "делать HTML-страницы, писать Telegram-ботов и модули для Heroku.\n\n" +
                            "Совет: открой файл и включи «📎 файл», тогда помощник видит твой код.",
                        color = Muted, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 6.dp)
                    )
                    Text("Попробуй:", color = Soft, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("Объясни этот код") { quick("explain") }
                        Chip("Найди баг") { quick("fix") }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip("Напиши бота на aiogram") { quick("bot") }
                        Chip("Модуль Heroku") { input.replaceAll("Напиши модуль для Heroku (Hikka): "); input.fileEnd() }
                    }
                }
            } else LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(msgs) { i, m ->
                    // живой пузырь только у ответа чата: генерация из редактора его не подменяет
                    val live = AiEngine.generating && m === AiChat.pendingReply
                    MessageBubble(
                        m, if (live) AiEngine.partial else m.text, live,
                        onCopy = { clip.setText(AnnotatedString(it)); note = "Скопировано" },
                        onInsert = { code -> note = if (onInsert(code)) "Вставлено в редактор" else "Открой файл, чтобы вставить код" }
                    )
                }
            }
        }
        if (note.isNotEmpty()) Text(note, color = Green, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().background(Color(0x224ADE80)).padding(horizontal = 12.dp, vertical = 4.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val on = AiChat.attach && file != null
            Chip(if (file != null) "📎 " + file.file.name else "📎 нет файла", on) { AiChat.attach = !AiChat.attach }
            Chip("Объяснить") { quick("explain") }
            Chip("Исправить") { quick("fix") }
            Chip("Сделай страницу") { quick("page") }
            Chip("Напиши бота") { quick("bot") }
            Chip("Напиши игру") { quick("game") }
        }
        Box(Modifier.fillMaxWidth().height(92.dp).padding(horizontal = 6.dp)) {
            CodeEditor(input, Modifier.fillMaxSize())
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showKb = !showKb }) { Text(if (showKb) "⌨ скрыть" else "⌨ клавиатура", color = Muted, fontSize = 12.sp) }
            Spacer(Modifier.weight(1f))
            if (AiEngine.generating) {
                if (AiChat.pendingReply != null) {
                    Button(onClick = { AiEngine.cancel() }, colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black)) { Text("Стоп") }
                } else {
                    // генерация идёт из редактора: «Стоп» здесь не показываем, чтобы не оборвать чужую задачу
                    Text("Помощник занят другой задачей", color = Muted, fontSize = 12.sp)
                }
            } else {
                Button(
                    onClick = { val t = input.text; if (t.isNotBlank() && send(t)) input.replaceAll("") }, // отклонено: текст остаётся
                    colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.Black)
                ) { Text("Отправить") }
            }
        }
        if (showKb) DevKeyboard(
            onText = { t -> input.insert(t) },
            onCmd = { c -> aiInputCmd(input, c) { clip.getText()?.text } }
        )
    }
}

/** Команды экранной клавиатуры для полей ввода ИИ (чат и описание). Developer: @yfeeeee */
internal fun aiInputCmd(input: EditorState, c: Cmd, pasted: () -> String?) {
    when (c) {
        Cmd.BACK -> input.backspace()
        Cmd.ENTER -> input.enter()
        Cmd.TAB -> input.tab()
        Cmd.LEFT -> input.left()
        Cmd.RIGHT -> input.right()
        Cmd.UP -> input.up()
        Cmd.DOWN -> input.down()
        Cmd.HOME -> input.home()
        Cmd.END -> input.end()
        Cmd.PASTE -> pasted()?.let { input.insert(it) }
        Cmd.DELWORD -> {
            // удалить слово слева от курсора: пробелы, затем слово (или знаки препинания)
            val t = input.text
            val end = input.cursor.coerceIn(0, t.length)
            var i = end
            while (i > 0 && t[i - 1].isWhitespace()) i--
            if (i > 0) {
                val wordy = t[i - 1].isLetterOrDigit() || t[i - 1] == '_'
                while (i > 0 && !t[i - 1].isWhitespace() && (t[i - 1].isLetterOrDigit() || t[i - 1] == '_') == wordy) i--
            }
            val n = end - i
            if (n > 0) repeat(n) { input.backspace() }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean = false, onClick: () -> Unit) {
    Text(
        label, color = if (on) Green else Soft, fontSize = 12.sp,
        modifier = Modifier.background(if (on) Color(0x334ADE80) else Color(0xFF471617), RoundedCornerShape(16.dp))
            .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

/** Состояние модели: скачать, прогресс, загрузка, предупреждения. Developer: @yfeeeee */
@Composable
private fun ModelStatusCard() {
    val ctx = LocalContext.current
    val st = ModelManager.state
    val warn = remember(AiPrefs.modelId, st) { AiEngine.memoryWarning(ctx) }
    val busy = st is ModelManager.State.Queued || st is ModelManager.State.WaitingWifi || st is ModelManager.State.Downloading
    // активная модель готова: её состояние не зависит от загрузки другой модели в фоне
    val ready = remember(st, AiPrefs.modelId) { ModelManager.isReady(ctx) }
    val active = remember(st, AiPrefs.modelId) { AiPrefs.selected(ctx) }
    // пока качается/проверяется/упала загрузка другой модели и активной нет, карточка показывает именно её
    val target = ModelCatalog.byId(ModelManager.targetId)
    val model = if (!ready && target != null && st !is ModelManager.State.NotDownloaded) target else active
    var pending by remember { mutableStateOf<ModelInfo?>(null) }
    var mobileFor by remember { mutableStateOf<ModelInfo?>(null) }
    DownloadDialog(pending) { pending = null }
    DownloadDialog(mobileFor, restart = true) { mobileFor = null }
    // availabilityChecked не Compose-состояние: до прогрева библиотеки опрашиваем его сами
    var checked by remember { mutableStateOf(LlamaBridge.availabilityChecked) }
    LaunchedEffect(checked) { while (!checked) { delay(300); checked = LlamaBridge.availabilityChecked } }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Удалить модель?") },
        text = { Text("Её придётся скачивать заново.") },
        confirmButton = {
            TextButton(onClick = {
                confirmDelete = false
                AiEngine.cancel(); AiEngine.unload(); ModelManager.delete(ctx, active)
            }) { Text("Удалить", color = Color(0xFFEF4444)) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } }
    )
    if (ready && AiPrefs.enabled && checked && LlamaBridge.available) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                (if (AiEngine.modelLoaded) "● модель в памяти" else "● модель готова") + " · " + active.title,
                color = Green, fontSize = 11.sp, modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { confirmDelete = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) { Text("Удалить модель", color = Accent, fontSize = 11.sp) }
        }
        if (warn != null) Text("⚠ $warn", color = Color(0xFFE3B341), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp))
        return
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).background(BgCard, RoundedCornerShape(10.dp)).padding(10.dp)) {
        when {
            !checked -> Text("Проверяю, доступен ли ИИ на этом устройстве…", color = Muted, fontSize = 13.sp)
            !LlamaBridge.available -> Text(
                "Нативная библиотека ИИ не загрузилась (нужен 64-битный ARM). Редактор и остальные вкладки работают как обычно.",
                color = Color(0xFFF87171), fontSize = 13.sp
            )
            !AiPrefs.enabled -> {
                Text("ИИ-помощник выключен.", color = Soft, fontSize = 13.sp)
                TextButton(onClick = { AiPrefs.enabled = true; AiPrefs.save(ctx) }) { Text("Включить", color = Green) }
            }
            else -> {
                Text(model.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    "Размер: " + ModelLogic.formatSize(model.sizeBytes) + ". Скачивается один раз, потом работает без интернета. Другие модели: Настройки, ИИ-помощник.",
                    color = Muted, fontSize = 12.sp
                )
                if (warn != null) Text("⚠ $warn", color = Color(0xFFE3B341), fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                Text(st.label(), color = if (st is ModelManager.State.Failed) Color(0xFFF87171) else Soft, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                if (st is ModelManager.State.Downloading) {
                    LinearProgressIndicator(progress = { (st.percent / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                } else if (st is ModelManager.State.Verifying) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Скачивать только по Wi-Fi", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = AiPrefs.wifiOnly, onCheckedChange = { AiPrefs.wifiOnly = it; AiPrefs.save(ctx) })
                }
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { ModelManager.cancel(ctx) }) { Text("Отмена", color = Accent) }
                        // загрузка «только Wi-Fi» стоит без Wi-Fi: предлагаем мобильную сеть (после подтверждения, прогресс начнётся заново)
                        if (st is ModelManager.State.WaitingWifi || ModelManager.wifiChangeNeedsRestart(ctx)) TextButton(onClick = {
                            mobileFor = model
                        }) { Text("Wi-Fi нет, скачать по мобильной сети?", color = Green) }
                    }
                } else if (st !is ModelManager.State.Verifying) {
                    Button(
                        onClick = { pending = model },
                        colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.Black)
                    ) { Text(if (st is ModelManager.State.Failed) "Повторить загрузку" else "Скачать") }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(m: ChatMsg, text: String, live: Boolean, onCopy: (String) -> Unit, onInsert: (String) -> Unit) {
    val user = m.role == "user"
    val bg = when { user -> Color(0xFF471617); m.isError -> Color(0x33F87171); else -> Color(0xFF2A0F10) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (user) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 340.dp).background(bg, RoundedCornerShape(12.dp)).padding(10.dp)
        ) {
            if (user || m.isError) {
                Text(text, color = if (m.isError) Color(0xFFF87171) else Color.White, fontSize = 14.sp, lineHeight = 20.sp)
            } else if (text.isEmpty()) {
                Text(if (live) "…" else "", color = Muted, fontSize = 14.sp)
            } else {
                AiMarkdown(text, streaming = live, onCopy = onCopy, onInsert = onInsert)
                if (m.truncated && !live) Text("Ответ мог оборваться: напиши «продолжи».", color = Color(0xFFE3B341), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Ответ модели: текст с простой разметкой и блоки кода с кнопками. Используется в чате и в окне «Объяснить». */
@Composable
fun AiMarkdown(text: String, streaming: Boolean, onCopy: ((String) -> Unit)?, onInsert: ((String) -> Unit)?) {
    val segs = remember(text) { AiLogic.parse(text) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        segs.forEach { s ->
            when (s) {
                is Segment.Text -> Text(inlineMd(s.text), color = Soft, fontSize = 14.sp, lineHeight = 20.sp)
                is Segment.Code -> CodeBlock(s, streaming && !s.closed, onCopy, onInsert)
            }
        }
    }
}

@Composable
private fun CodeBlock(c: Segment.Code, live: Boolean, onCopy: ((String) -> Unit)?, onInsert: ((String) -> Unit)?) {
    Column(Modifier.fillMaxWidth().background(Color(0xFF120606), RoundedCornerShape(8.dp))) {
        Row(Modifier.fillMaxWidth().background(Color(0xFF331817), RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (c.lang.isEmpty()) "код" else c.lang, color = Accent, fontSize = 11.sp, modifier = Modifier.weight(1f))
            if (!live) {
                if (onCopy != null) TextButton(onClick = { onCopy(c.code) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text("Копировать", color = Soft, fontSize = 11.sp) }
                if (onInsert != null) TextButton(onClick = { onInsert(c.code) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text("Вставить в редактор", color = Green, fontSize = 11.sp) }
            } else Text("пишу…", color = Color(0xFFE3B341), fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp))
        }
        Text(
            c.code + if (live) "▏" else "", color = Color(0xFFE6EDF3), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp,
            softWrap = false, modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp)
        )
    }
}

private val INLINE = Regex("\\*\\*(.+?)\\*\\*|`([^`\\n]+)`")

/** Минимальная разметка: **жирный**, `код`, заголовки # и маркеры списка. */
private fun inlineMd(src: String): AnnotatedString = buildAnnotatedString {
    val lines = src.split('\n')
    lines.forEachIndexed { i, raw ->
        var line = raw
        var bold = false
        val h = Regex("^#{1,6}\\s+(.*)$").matchEntire(line)
        if (h != null) { line = h.groupValues[1]; bold = true }
        else if (line.startsWith("- ") || line.startsWith("* ")) line = "• " + line.substring(2)
        if (i > 0) append('\n')
        var pos = 0
        for (m in INLINE.findAll(line)) {
            if (m.range.first > pos) pushPlain(line.substring(pos, m.range.first), bold)
            if (m.groupValues[1].isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) { append(m.groupValues[1]) }
            else withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = Color(0xFF120606), color = Color(0xFFF48972))) { append(m.groupValues[2]) }
            pos = m.range.last + 1
        }
        if (pos < line.length) pushPlain(line.substring(pos), bold)
    }
}

private fun AnnotatedString.Builder.pushPlain(s: String, bold: Boolean) {
    if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Color.White)) { append(s) } else append(s)
}
