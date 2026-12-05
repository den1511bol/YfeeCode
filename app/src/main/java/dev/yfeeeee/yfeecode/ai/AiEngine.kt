// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.yfeeeee.yfeecode.EditorState
import dev.yfeeeee.yfeecode.Lang
import java.io.File
import java.util.concurrent.Executors

/** Итог одного запроса к модели. */
data class AiResult(
    val text: String,
    val ok: Boolean,
    val error: String? = null,
    val cancelled: Boolean = false,
    /** Ответ, вероятно, оборван (упёрлись в лимит токенов). */
    val truncated: Boolean = false
)

/**
 * Фасад над LlamaBridge. Все нативные вызовы идут на ОДНОМ выделенном потоке.
 * Состояние для UI (Compose): [generating], [partial], [statusText], [modelLoaded].
 * Колбэки onDone вызываются на главном потоке. Любая ошибка превращается в AiResult, исключений наружу нет.
 */
object AiEngine {
    private const val IDLE_UNLOAD_MS = 120_000L

    /** Сообщение для задач правок, когда код не помещается в окно контекста модели. */
    const val TOO_BIG = "Код слишком большой для этой модели, выдели фрагмент поменьше."

    private val exec = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "ai-engine", 8L * 1024 * 1024).apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())

    /** Идёт генерация. */
    var generating by mutableStateOf(false)
        private set
    /** Текст, который сейчас стримится (обновляется примерно 20 раз в секунду). */
    var partial by mutableStateOf("")
        private set
    /** Короткий статус: «Загружаю модель…», «Думаю…», пусто если простаивает. */
    var statusText by mutableStateOf("")
        private set
    var modelLoaded by mutableStateOf(false)
        private set

    @Volatile private var cancelled = false
    @Volatile private var nCtx = 4096
    private var inited = false

    // Только поток ai-engine: какая модель и с каким окном загружена, подготовлена ли нативная часть.
    private var loadedPath: String? = null
    private var loadedCtx = 0
    private var nativePrepared = false

    /** Сообщение о том, что загрузка модели остановлена кнопкой «Стоп» (это не ошибка). */
    private const val LOAD_CANCELLED = "\u0000cancelled"

    private val idleRunnable = Runnable {
        if (!generating) exec.execute { unloadNow() }
    }

    private val callbacks = object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
            // выгружаем модель под давлением памяти (и когда процесс ушёл в фон надолго)
            if (level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW..ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
            ) exec.execute { unloadNow() }
        }
        override fun onConfigurationChanged(newConfig: Configuration) {}
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onLowMemory() { exec.execute { unloadNow() } }
    }

    fun init(ctx: Context) {
        if (inited) return
        inited = true
        try { ctx.applicationContext.registerComponentCallbacks(callbacks) } catch (_: Throwable) { }
        val app = ctx.applicationContext
        try { exec.execute { prepareNative(app) } } catch (_: Throwable) { }
    }

    /** Один раз на потоке ai-engine до первой загрузки: проверка библиотеки и каталог CPU-бэкендов ggml. */
    private fun prepareNative(app: Context) {
        if (nativePrepared) return
        nativePrepared = true
        try {
            if (LlamaBridge.warmUp()) LlamaBridge.setBackendDir(app.applicationInfo.nativeLibraryDir)
        } catch (_: Throwable) { }
    }

    /** Размер окна контекста для выбранной модели и ОЗУ: 2048 для 0.5B или слабого телефона, иначе 4096. */
    fun ctxFor(ctx: Context): Int {
        val app = ctx.applicationContext
        val smallModel = try { AiPrefs.selected(app).id.contains("0_5b") } catch (_: Throwable) { false }
        return if (smallModel || ModelLogic.needsSmallModel(ModelCatalog.totalRamMb(app))) 2048 else 4096
    }

    /** Предупреждение о малой ОЗУ или null. */
    fun memoryWarning(ctx: Context): String? {
        val mb = ModelCatalog.totalRamMb(ctx.applicationContext)
        return if (ModelLogic.needsSmallModel(mb)) String.format(java.util.Locale.US, "Мало памяти (%.1f ГБ ОЗУ): помощник может работать медленно, лучше лёгкая модель 0.5B.", mb / 1024.0) else null
    }

    /** Почему запрос сейчас невозможен (понятное сообщение) или null, если можно работать. */
    fun problem(ctx: Context): String? {
        val app = ctx.applicationContext
        init(app)
        if (!LlamaBridge.available) {
            if (!LlamaBridge.availabilityChecked) return "Проверяю доступность ИИ… попробуй ещё раз через секунду."
            return "Нативная библиотека ИИ недоступна на этом устройстве (нужен 64-битный ARM). Остальное приложение работает как обычно."
        }
        if (!AiPrefs.enabled) return "ИИ-помощник выключен в настройках."
        if (!ModelManager.isReady(app)) return "Модель ещё не скачана. Открой вкладку «ИИ» и нажми «Скачать»."
        return null
    }

    /** Токенов на промпт: контекст минус место под ответ и небольшой запас. */
    fun promptBudget(spec: GenSpec, ctx: Context? = null): Int {
        if (ctx != null) nCtx = ctxFor(ctx)
        return (nCtx - spec.maxTokens - 64).coerceAtLeast(256)
    }

    /** Сколько символов файла разумно класть в контекст при текущем размере окна (с [ctx] размер считается заново). */
    fun fileContextChars(ctx: Context? = null): Int {
        if (ctx != null) nCtx = ctxFor(ctx)
        return Prompts.fileContextChars(nCtx)
    }

    private fun toParams(s: GenSpec) = LlamaBridge.GenParams(
        maxTokens = s.maxTokens, temperature = s.temperature, topP = s.topP, topK = s.topK, repeatPenalty = s.repeatPenalty
    )

    /** Запрос в режиме чата. [messages] — полная история с system первым сообщением. */
    fun chat(ctx: Context, messages: List<Pair<String, String>>, spec0: GenSpec, strict: Boolean = false, onDone: (AiResult) -> Unit) {
        // сначала причина недоступности (нет библиотеки / модели): она понятнее, чем «слишком много кода»
        problem(ctx)?.let { onDone(AiResult("", false, it)); return }
        val spec = Prompts.forCtx(spec0, ctxFor(ctx))
        // задачи правок (strict): код резать нельзя, лучше честно отказать, чем получить ответ на огрызок
        if (strict && !AiLogic.fits(messages, promptBudget(spec, ctx))) { onDone(AiResult("", false, TOO_BIG)); return }
        submit(ctx, onDone) {
            var attempt = 0
            val nc = nCtx // локальная копия: ensureLoaded уже выставил размер окна для этого запроса
            var budget = (nc - spec.maxTokens - 64).coerceAtLeast(256)
            var result: AiResult? = null
            while (result == null) {
                val msgs = if (strict) messages else AiLogic.fitLast(AiLogic.trimHistory(messages, budget), budget)
                val sb = StringBuilder()
                var n = 0
                var last = 0L
                val out = LlamaBridge.chat(msgs, toParams(spec)) { piece ->
                    sb.append(piece); n++
                    val now = SystemClock.uptimeMillis()
                    if (now - last > 50) { last = now; partial = sb.toString() }
                    !cancelled
                }
                val err = LlamaBridge.lastError()
                val text = if (out.isNotBlank()) out else sb.toString()
                if (text.isBlank() && !cancelled && err.isNotBlank() && err != LlamaBridge.CANCELLED) {
                    if (!strict && attempt < 2 && AiLogic.isContextOverflow(err)) {
                        attempt++; budget = budget * 2 / 3
                        partial = ""
                        continue // повтор с сокращённой историей
                    }
                    result = AiResult("", false, "Ошибка ядра ИИ: $err")
                } else {
                    partial = text
                    // n считает куски колбэка, а не токены: у предела (почти все токены) смотрим ещё и на вид ответа
                    val truncated = !cancelled && (n >= spec.maxTokens - 1 || (n * 5 >= spec.maxTokens * 4 && AiLogic.looksTruncated(text)))
                    result = AiResult(text, true, cancelled = cancelled, truncated = truncated)
                }
            }
            result
        }
    }

    /** Дописывание кода (FIM) между [prefix] и [suffix]. В AiResult.text только вставка. */
    fun complete(ctx: Context, prefix: String, suffix: String, onDone: (AiResult) -> Unit) {
        submit(ctx, onDone) {
            val nc = nCtx // локальная копия: ensureLoaded уже выставил размер окна для этого запроса
            val spec = Prompts.fimSpec(nc)
            val stops = Prompts.fimStops(nc)
            val blank = Prompts.fimBlankStop(nc)
            val sb = StringBuilder()
            var n = 0
            var last = 0L
            val out = LlamaBridge.complete(Prompts.fim(prefix, suffix), stops, toParams(spec)) { piece ->
                sb.append(piece); n++
                val now = SystemClock.uptimeMillis()
                if (now - last > 50) { last = now; partial = AiLogic.cleanFim(sb.toString(), stops, suffix, blank) }
                !cancelled
            }
            val err = LlamaBridge.lastError()
            val raw = if (out.isNotBlank()) out else sb.toString()
            if (raw.isBlank() && !cancelled && err.isNotBlank() && err != LlamaBridge.CANCELLED) return@submit AiResult("", false, "Ошибка ядра ИИ: $err")
            val text = AiLogic.cleanFim(raw, stops, suffix, blank)
            partial = text
            AiResult(text, true, cancelled = cancelled, truncated = n * 5 >= spec.maxTokens * 4)
        }
    }

    /** Остановить текущую генерацию. */
    fun cancel() {
        if (!generating) return
        cancelled = true
        statusText = "Останавливаю…"
        // nativeCancel не блокирует («never blocks»): вызываем синхронно, флаг отмены липкий
        try { LlamaBridge.cancel() } catch (_: Throwable) { }
    }

    /** Выгрузить модель из памяти (после текущей задачи). */
    fun unload() { exec.execute { unloadNow() } }

    private fun submit(ctx: Context, onDone: (AiResult) -> Unit, job: () -> AiResult) {
        val app = ctx.applicationContext
        val p = problem(app)
        if (p != null) { onDone(AiResult("", false, p)); return }
        if (generating) { onDone(AiResult("", false, "Помощник занят предыдущим запросом. Подожди или нажми «Стоп».")); return }
        cancelled = false
        // новый запрос пользователя: сбрасываем липкий флаг отмены (не между автоповторами одного запроса)
        try { LlamaBridge.resetCancel() } catch (_: Throwable) { }
        nCtx = ctxFor(app)
        generating = true
        partial = ""
        statusText = "Думаю…"
        main.removeCallbacks(idleRunnable)
        exec.execute {
            val res: AiResult = try {
                val loadErr = ensureLoaded(app)
                when {
                    loadErr == LOAD_CANCELLED -> AiResult("", true, cancelled = true)
                    loadErr != null -> AiResult("", false, loadErr)
                    else -> job()
                }
            } catch (t: Throwable) {
                AiResult("", false, if (t is OutOfMemoryError) "Не хватило памяти для ИИ. Закрой другие приложения и попробуй снова." else "Сбой ИИ: " + (t.message ?: t.javaClass.simpleName))
            }
            main.post {
                generating = false
                statusText = ""
                main.removeCallbacks(idleRunnable)
                main.postDelayed(idleRunnable, IDLE_UNLOAD_MS)
                try { onDone(res) } catch (_: Throwable) { }
            }
        }
    }

    /**
     * Грузит модель, если она не загружена, и перезагружает при смене файла модели или размера окна.
     * Возвращает текст ошибки, [LOAD_CANCELLED] (остановлено кнопкой) или null. Вызывается только с потока движка.
     */
    private fun ensureLoaded(app: Context): String? {
        prepareNative(app)
        val f: File = ModelManager.modelFile(app) ?: return "Файл модели не найден. Скачай модель заново на вкладке «ИИ»."
        val ctxSize = ctxFor(app)
        nCtx = ctxSize
        if (LlamaBridge.isLoaded()) {
            if (loadedPath == f.absolutePath && loadedCtx == ctxSize) { modelLoaded = true; return null }
            try { LlamaBridge.unload() } catch (_: Throwable) { }
            loadedPath = null
            modelLoaded = false
        }
        statusText = "Загружаю модель…"
        val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 4)
        val ok = LlamaBridge.load(f.absolutePath, ctxSize, threads)
        if (!ok) {
            modelLoaded = false
            loadedPath = null
            val e = LlamaBridge.lastError()
            if (e == LlamaBridge.CANCELLED || cancelled) return LOAD_CANCELLED
            return "Не удалось загрузить модель" + (if (e.isNotBlank()) ": $e" else ". Возможно, не хватает памяти.")
        }
        loadedPath = f.absolutePath
        loadedCtx = ctxSize
        modelLoaded = true
        statusText = "Думаю…"
        return null
    }

    private fun unloadNow() {
        try { if (LlamaBridge.isLoaded()) LlamaBridge.unload() } catch (_: Throwable) { }
        loadedPath = null
        modelLoaded = false
    }
}

/** Реплика в чате. [text] — Compose-состояние (дополняется при стриминге). */
class ChatMsg(val role: String, text: String, val isError: Boolean = false) {
    var text by mutableStateOf(text)
    /** Ответ, вероятно, оборван по лимиту токенов. */
    var truncated by mutableStateOf(false)
}

/** Память диалога и поле ввода чата живут здесь, чтобы переживать переключение вкладок. */
object AiChat {
    val messages = mutableStateListOf<ChatMsg>()
    /** Прикладывать открытый файл как контекст. */
    var attach by mutableStateOf(true)
    /** Заготовка для поля ввода (например, из «Спросить про код»); экран забирает её один раз. */
    var draft by mutableStateOf<String?>(null)
    /** Ответ, который сейчас пишется для чата (живой пузырь). Генерация из редактора его не трогает. */
    var pendingReply by mutableStateOf<ChatMsg?>(null)
        private set
    private const val MAX_MSGS = 40

    private var inputState: EditorState? = null
    fun input(ctx: Context): EditorState =
        inputState ?: EditorState(File(ctx.applicationContext.cacheDir, "ai_input.txt"), "", autoTag = false).also { it.autoFix = false; inputState = it }

    fun clear() {
        if (AiEngine.generating && pendingReply != null) AiEngine.cancel()
        pendingReply = null
        messages.clear()
    }

    /** Отправить вопрос. [file] — открытый файл для контекста (если [attach]). */
    fun send(ctx: Context, userText: String, fileName: String?, lang: Lang, code: String?): Boolean {
        val q = userText.trim()
        if (q.isEmpty() || AiEngine.generating) return false
        AiEngine.problem(ctx)?.let { p ->
            messages.add(ChatMsg("assistant", p, isError = true))
            while (messages.size > MAX_MSGS) messages.removeAt(0)
            return false
        }
        val nCtx = AiEngine.ctxFor(ctx)
        val system = if (attach && fileName != null && !code.isNullOrBlank())
            Prompts.withFileContext(fileName, lang, code, AiEngine.fileContextChars(ctx), q, nCtx) else Prompts.chatSystem(q, lang, nCtx)
        val hist = ArrayList<Pair<String, String>>()
        hist.add("system" to system)
        for (m in messages) if (!m.isError && m.text.isNotBlank()) hist.add(m.role to m.text)
        hist.add("user" to q)
        messages.add(ChatMsg("user", q))
        val reply = ChatMsg("assistant", "")
        messages.add(reply)
        while (messages.size > MAX_MSGS) messages.removeAt(0)
        pendingReply = reply
        AiEngine.chat(ctx, hist, Prompts.CHAT) { r ->
            val stillThere = pendingReply === reply
            if (stillThere) pendingReply = null
            // чат очищен во время генерации: результат (и ошибка) в новый чат не попадает
            if (!stillThere && reply !in messages) return@chat
            when {
                !r.ok -> { messages.remove(reply); messages.add(ChatMsg("assistant", r.error ?: "Ошибка", isError = true)) }
                r.text.isBlank() -> { messages.remove(reply); if (!r.cancelled) messages.add(ChatMsg("assistant", "Пустой ответ. Попробуй переформулировать вопрос.", isError = true)) }
                else -> { reply.text = r.text; reply.truncated = r.truncated }
            }
        }
        return true
    }
}
