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
    }

    /** Предупреждение о малой ОЗУ или null. */
    fun memoryWarning(ctx: Context): String? {
        val mb = ModelCatalog.totalRamMb(ctx.applicationContext)
        return if (mb in 1..3499) String.format(java.util.Locale.US, "Мало памяти (%.1f ГБ ОЗУ): помощник может работать медленно, лучше лёгкая модель 0.5B.", mb / 1024.0) else null
    }

    /** Почему запрос сейчас невозможен (понятное сообщение) или null, если можно работать. */
    fun problem(ctx: Context): String? {
        val app = ctx.applicationContext
        init(app)
        if (!LlamaBridge.available) return "Нативная библиотека ИИ недоступна на этом устройстве (нужен 64-битный ARM). Остальное приложение работает как обычно."
        if (!AiPrefs.enabled) return "ИИ-помощник выключен в настройках."
        if (!ModelManager.isReady(app)) return "Модель ещё не скачана. Открой вкладку «ИИ» и нажми «Скачать»."
        return null
    }

    /** Токенов на промпт: контекст минус место под ответ и небольшой запас. */
    fun promptBudget(spec: GenSpec): Int = (nCtx - spec.maxTokens - 64).coerceAtLeast(256)

    /** Сколько символов файла разумно класть в контекст при текущем размере окна. */
    fun fileContextChars(): Int = if (nCtx <= 2048) 2000 else 4500

    private fun toParams(s: GenSpec) = LlamaBridge.GenParams(
        maxTokens = s.maxTokens, temperature = s.temperature, topP = s.topP, topK = s.topK, repeatPenalty = s.repeatPenalty
    )

    /** Запрос в режиме чата. [messages] — полная история с system первым сообщением. */
    fun chat(ctx: Context, messages: List<Pair<String, String>>, spec: GenSpec, onDone: (AiResult) -> Unit) {
        submit(ctx, onDone) {
            var attempt = 0
            var budget = promptBudget(spec)
            var result: AiResult? = null
            while (result == null) {
                val msgs = AiLogic.fitLast(AiLogic.trimHistory(messages, budget), budget)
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
                if (text.isBlank() && !cancelled && err.isNotBlank()) {
                    if (attempt < 2 && AiLogic.isContextOverflow(err)) {
                        attempt++; budget = budget * 2 / 3
                        partial = ""
                        continue // повтор с сокращённой историей
                    }
                    result = AiResult("", false, "Ошибка ядра ИИ: $err")
                } else {
                    partial = text
                    result = AiResult(text, true, cancelled = cancelled, truncated = !cancelled && AiLogic.looksTruncated(text, n >= spec.maxTokens - 1))
                }
            }
            result
        }
    }

    /** Дописывание кода (FIM) между [prefix] и [suffix]. В AiResult.text только вставка. */
    fun complete(ctx: Context, prefix: String, suffix: String, onDone: (AiResult) -> Unit) {
        submit(ctx, onDone) {
            val spec = Prompts.FIM
            val sb = StringBuilder()
            var n = 0
            var last = 0L
            val out = LlamaBridge.complete(Prompts.fim(prefix, suffix), Prompts.FIM_STOPS, toParams(spec)) { piece ->
                sb.append(piece); n++
                val now = SystemClock.uptimeMillis()
                if (now - last > 50) { last = now; partial = AiLogic.cleanFim(sb.toString()) }
                !cancelled
            }
            val err = LlamaBridge.lastError()
            val raw = if (out.isNotBlank()) out else sb.toString()
            if (raw.isBlank() && !cancelled && err.isNotBlank()) return@submit AiResult("", false, "Ошибка ядра ИИ: $err")
            val text = AiLogic.cleanFim(raw)
            partial = text
            AiResult(text, true, cancelled = cancelled, truncated = n >= spec.maxTokens - 1)
        }
    }

    /** Остановить текущую генерацию. */
    fun cancel() {
        if (!generating) return
        cancelled = true
        statusText = "Останавливаю…"
        // cancel() не должен ждать главный поток, поэтому отдельным коротким потоком
        Thread { try { LlamaBridge.cancel() } catch (_: Throwable) { } }.start()
    }

    /** Выгрузить модель из памяти (после текущей задачи). */
    fun unload() { exec.execute { unloadNow() } }

    private fun submit(ctx: Context, onDone: (AiResult) -> Unit, job: () -> AiResult) {
        val app = ctx.applicationContext
        val p = problem(app)
        if (p != null) { onDone(AiResult("", false, p)); return }
        if (generating) { onDone(AiResult("", false, "Помощник занят предыдущим запросом. Подожди или нажми «Стоп».")); return }
        cancelled = false
        generating = true
        partial = ""
        statusText = "Думаю…"
        main.removeCallbacks(idleRunnable)
        exec.execute {
            val res: AiResult = try {
                val loadErr = ensureLoaded(app)
                if (loadErr != null) AiResult("", false, loadErr) else job()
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

    /** Грузит модель, если она не загружена. Возвращает текст ошибки или null. Вызывается только с потока движка. */
    private fun ensureLoaded(app: Context): String? {
        if (LlamaBridge.isLoaded()) { modelLoaded = true; return null }
        statusText = "Загружаю модель…"
        val f: File = ModelManager.modelFile(app) ?: return "Файл модели не найден. Скачай модель заново на вкладке «ИИ»."
        val ramMb = ModelCatalog.totalRamMb(app)
        val small = AiPrefs.selected(app).id.contains("0_5b") || (ramMb in 1..3499)
        val ctxSize = if (small) 2048 else 4096
        val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 4)
        nCtx = ctxSize
        val ok = LlamaBridge.load(f.absolutePath, ctxSize, threads)
        if (!ok) {
            modelLoaded = false
            val e = LlamaBridge.lastError()
            return "Не удалось загрузить модель" + (if (e.isNotBlank()) ": $e" else ". Возможно, не хватает памяти.")
        }
        modelLoaded = true
        statusText = "Думаю…"
        return null
    }

    private fun unloadNow() {
        try { if (LlamaBridge.isLoaded()) LlamaBridge.unload() } catch (_: Throwable) { }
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
    private const val MAX_MSGS = 40

    private var inputState: EditorState? = null
    fun input(ctx: Context): EditorState =
        inputState ?: EditorState(File(ctx.applicationContext.cacheDir, "ai_input.txt"), "", autoTag = false).also { inputState = it }

    fun clear() {
        if (AiEngine.generating) AiEngine.cancel()
        messages.clear()
    }

    /** Отправить вопрос. [file] — открытый файл для контекста (если [attach]). */
    fun send(ctx: Context, userText: String, fileName: String?, lang: Lang, code: String?) {
        val q = userText.trim()
        if (q.isEmpty() || AiEngine.generating) return
        val system = if (attach && fileName != null && !code.isNullOrBlank())
            Prompts.withFileContext(fileName, lang, code, AiEngine.fileContextChars()) else Prompts.SYSTEM
        val hist = ArrayList<Pair<String, String>>()
        hist.add("system" to system)
        for (m in messages) if (!m.isError && m.text.isNotBlank()) hist.add(m.role to m.text)
        hist.add("user" to q)
        messages.add(ChatMsg("user", q))
        val reply = ChatMsg("assistant", "")
        messages.add(reply)
        while (messages.size > MAX_MSGS) messages.removeAt(0)
        AiEngine.chat(ctx, hist, Prompts.CHAT) { r ->
            when {
                !r.ok -> { messages.remove(reply); messages.add(ChatMsg("assistant", r.error ?: "Ошибка", isError = true)) }
                r.text.isBlank() -> { messages.remove(reply); if (!r.cancelled) messages.add(ChatMsg("assistant", "Пустой ответ. Попробуй переформулировать вопрос.", isError = true)) }
                else -> { reply.text = r.text; reply.truncated = r.truncated }
            }
        }
    }
}
