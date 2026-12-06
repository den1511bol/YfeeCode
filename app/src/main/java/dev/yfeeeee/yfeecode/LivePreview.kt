// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

/**
 * Live Preview logic for pygame files: pure Kotlin, no Android and no Compose, so it is checked by tools/preview/LivePreviewTest.kt.
 *
 * Rules:
 *  - debounce: every edit resets the timer, the preview is restarted only after [intervalSec] seconds without edits;
 *  - the text is compared by hash with the text of the last run: no restart if it has not changed (an edit and its undo cost nothing);
 *  - there is no queue of restarts: only the latest text matters (one "pending" slot); the host keeps one process; a restart is
 *    an in-place script replacement in a running PiP process (PygameBridge hot restart) or, when that is not possible, kill + start;
 *  - the preview [Mode] decides how it is shown: PIP (small corner window over the editor, default), SPLIT (split screen) or MANUAL
 *    (banner only); [autoLaunchAllowed] says whether the timer may start the window by itself. Without a place where the window does not
 *    take the screen away from the editor the timer never starts or restarts it: it only shows the OFFER banner, the start happens on
 *    the user's tap ([runNow]). PIP without PiP support on the device falls back to the SPLIT rules;
 *  - results (error / offer / failure) are recorded only for the text that is still current; a stale result is dropped;
 *  - [tick] and [runNow] never run in parallel (one "ticking" slot), so an old run cannot overwrite the hash of a newer one;
 *  - a syntax error is reported and the process is NOT started (the previous preview keeps running);
 *  - the editor text is never changed here: on any failure the text stays in the editor.
 *
 * Time comes from the [clock] lambda (milliseconds), the world from [Host]. Methods are synchronized, but the host is never called
 * under the lock (a syntax check can take a while), so the UI thread is not blocked by [tick] running on another thread.
 */
class LivePreview(private val host: Host, private val clock: () -> Long) {

    interface Host {
        /** Result of the existing syntax_check ("line|message") or null when the text compiles. */
        fun syntaxError(text: String): String?
        /** May the preview be (re)started by the timer without taking the screen away from the editor ([autoLaunchAllowed] for the current mode). */
        fun canAutoLaunch(): Boolean
        /** Saves the file and (re)starts the preview: kills the old process if there is one. false = could not start. */
        fun start(text: String): Boolean
    }

    /** How the preview is shown (setting "Live Preview mode"); [id] is stored in the settings. */
    enum class Mode(val id: Int) {
        /** Small picture-in-picture window in the corner over the editor (Android 8+), default. */
        PIP(0),
        /** Split screen: the window opens next to the editor. */
        SPLIT(1),
        /** Banner "code changed: update the preview" / the play button only. */
        MANUAL(2);

        companion object {
            fun fromId(id: Int): Mode = values().firstOrNull { it.id == id } ?: PIP
        }
    }

    enum class Result { IDLE, WAITING, STARTED, SYNTAX_ERROR, OFFER, FAILED }

    /** Live Preview switch from the settings. */
    @Volatile var enabled = false
    /** Pause after the last edit, seconds; always inside [MIN_SEC]..[MAX_SEC]. */
    @Volatile var intervalSec = DEFAULT_SEC
        set(v) { field = coerceInterval(v) }

    /** "Code changed: update the preview" banner (fallback when the preview cannot be shown next to the editor). */
    @get:Synchronized var offer = false
        private set
    /** Last syntax error ("line|message") that stopped a start, or null. */
    @get:Synchronized var error: String? = null
        private set
    /** Last start problem (file could not be saved, activity not started), or null. */
    @get:Synchronized var failure: String? = null
        private set

    private var current: String? = null
    private var curHash = 0L
    private var lastEditAt = 0L
    private var lastRunHash: Long? = null
    private var attemptedHash: Long? = null
    private var ticking = false

    /** Called on every change of the editor text (and once with the opened text, which becomes the baseline). */
    @Synchronized fun onTextChanged(text: String) {
        val h = hash(text)
        if (current == null) {
            current = text; curHash = h; lastEditAt = clock()
            if (lastRunHash == null) lastRunHash = h // the opened text is not an edit: nothing to restart
            return
        }
        if (h == curHash) return
        current = text; curHash = h; lastEditAt = clock()
        error = null; failure = null
        attemptedHash = null
        if (h == lastRunHash) offer = false // back to what runs now
    }

    /** True when the current text differs from the last run and nothing was decided about it yet. */
    @Synchronized fun isPending(): Boolean = enabled && current != null && curHash != lastRunHash && curHash != attemptedHash

    private var gate = Result.IDLE

    /** Under the lock: decides whether the work is due now. null = nothing to do (the reason is in [gate]). */
    private fun begin(): Pair<String, Long>? = synchronized(this) {
        val text = current
        if (ticking || text == null || !isPending()) {
            gate = Result.IDLE
            null
        } else if (clock() - lastEditAt < intervalSec * 1000L) {
            gate = Result.WAITING
            null
        } else {
            ticking = true
            text to curHash
        }
    }

    /** Periodic call (for example every 500 ms). Does the work when the pause is over. */
    fun tick(): Result {
        val job = begin() ?: return synchronized(this) { gate }
        val text = job.first
        val h = job.second
        try {
            val err = host.syntaxError(text)
            if (err != null) {
                return recordSyntax(h, err)
            }
            if (!host.canAutoLaunch()) {
                return synchronized(this) {
                    if (h != curHash) Result.WAITING // edited meanwhile: the banner is for the newer text
                    else { attemptedHash = h; offer = true; error = null; Result.OFFER }
                }
            }
            return finishStart(text, h)
        } finally {
            synchronized(this) { ticking = false }
        }
    }

    /** Manual run (the play button or the banner): ignores the switch and the pause, but checks the syntax first. */
    fun runNow(text: String, acquired: () -> Unit = {}, released: () -> Unit = {}): Result {
        val h = hash(text)
        // not in parallel with tick() (or another runNow): WAITING = busy, try again
        val busy = synchronized(this) { if (ticking) true else { ticking = true; false } }
        if (busy) return Result.WAITING
        try {
            acquired() // the slot is ours: a one-run host flag set here cannot be seen by a tick() that is not running
            val err = host.syntaxError(text)
            if (err != null) return recordSyntax(h, err)
            return finishStart(text, h)
        } finally {
            try { released() } finally { synchronized(this) { ticking = false } }
        }
    }

    private fun recordSyntax(h: Long, err: String): Result {
        synchronized(this) {
            if (h == curHash) { attemptedHash = h; error = err; offer = false }
        }
        return Result.SYNTAX_ERROR
    }

    private fun finishStart(text: String, h: Long): Result {
        val ok = try { host.start(text) } catch (_: Throwable) { false }
        synchronized(this) {
            if (ok) {
                lastRunHash = h // the start really happened with this text, whatever the editor holds now
                if (h == curHash) { attemptedHash = null; offer = false; error = null; failure = null }
            } else if (h == curHash) {
                attemptedHash = h; failure = "не удалось запустить предпросмотр"
            }
        }
        return if (ok) Result.STARTED else Result.FAILED
    }

    /** The preview was stopped by the user: the banner makes no sense any more. */
    @Synchronized fun onStopped() { offer = false }

    companion object {
        const val MIN_SEC = 3
        const val MAX_SEC = 120
        const val DEFAULT_SEC = 10

        /**
         * May the timer open / update the preview window itself in this mode. PIP: yes when the device supports PiP, otherwise the old
         * rule (split screen only); SPLIT: only while the editor is in split screen; MANUAL: never (banner only).
         */
        fun autoLaunchAllowed(mode: Mode, inSplitScreen: Boolean, pipSupported: Boolean): Boolean = when (mode) {
            Mode.PIP -> if (pipSupported) true else inSplitScreen
            Mode.SPLIT -> inSplitScreen
            Mode.MANUAL -> false
        }

        /** The window is shown as a PiP window (mode PIP and the device can do it). */
        fun usesPip(mode: Mode, pipSupported: Boolean): Boolean = mode == Mode.PIP && pipSupported

        fun coerceInterval(v: Int): Int = if (v < MIN_SEC) MIN_SEC else if (v > MAX_SEC) MAX_SEC else v

        /** 64-bit FNV-1a of the text. */
        fun hash(s: String): Long {
            var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
            for (ch in s) {
                h = (h xor ch.code.toLong()) * 0x100000001b3L
            }
            return h
        }

        private val pygameImport = Regex("""(?m)^[ \t]*(?:from[ \t]+(?:pygame|pgame)\b|import[ \t]+(?:[\w.]+(?:[ \t]+as[ \t]+\w+)?[ \t]*,[ \t]*)*(?:pygame|pgame)\b)""")

        /** Does the source import pygame or pgame (the YfeeCode game engine; always graphics). */
        fun isPygameSource(text: String): Boolean = pygameImport.containsMatchIn(text)
    }
}
