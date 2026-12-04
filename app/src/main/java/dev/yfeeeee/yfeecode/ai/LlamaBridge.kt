// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

/**
 * Receives the generated text piece by piece. Return false to stop the generation.
 *
 * It runs on the thread that called chat/complete while the native request lock is held. Do NOT call
 * [LlamaBridge.load], [LlamaBridge.unload], [LlamaBridge.chat] or [LlamaBridge.complete] from inside it: such a call is
 * refused (empty result / false and a non-empty lastError) instead of dead-locking. [LlamaBridge.cancel] is allowed.
 */
fun interface TokenCallback {
    fun onToken(piece: String): Boolean
}

/**
 * JNI bridge to llama.cpp (libyfeellm.so, arm64-v8a only).
 *
 * The library is loaded lazily (never at application start): call [warmUp] once from a background thread (AiEngine does).
 * Any failure is caught: [available] becomes false and [lastLoadError] explains why. [available] itself never loads
 * the library on the calling thread (it is safe to read from composition): until the first check finishes it is
 * false and starts [warmUp] on a daemon thread, so a later read gives the real value. All wrappers (load, unload,
 * isLoaded, chat, complete, cancel, lastError, sysInfo) load the library on the calling thread if needed (they are
 * meant for background threads) and never throw.
 *
 * Cancel protocol: the cancel flag is sticky. Call [resetCancel] once before every new user request (not between
 * automatic retries of the same request); a [cancel] that arrives before the request starts then stops it at once.
 * A load stopped by [cancel]/[unload] makes [load] return false with [wasCancelled] == true (lastError() == [CANCELLED]):
 * show it as "stopped", not as a load error.
 *
 * ИИ зависит от jniLibs.useLegacyPackaging = true (app/build.gradle.kts): CPU-варианты libggml-cpu-*.so ищутся в
 * каталоге нативных библиотек; для надёжности передайте его через [setBackendDir]. The raw `native*` functions are the JNI
 * contract; call them only through the wrappers. The native side runs one request at a time; [cancel] may be called
 * from any thread.
 */
object LlamaBridge {

    /** Generation settings. temperature <= 0 means greedy decoding. */
    data class GenParams(
        val maxTokens: Int = 512,
        val temperature: Float = 0.2f,
        val topP: Float = 0.9f,
        val topK: Int = 40,
        val repeatPenalty: Float = 1.05f,
    )

    @Volatile
    var lastLoadError: String = ""
        private set

    /** Value of [lastError] after a load or a request stopped by the user. */
    const val CANCELLED = "cancelled"

    private const val UNKNOWN = 0
    private const val READY = 1
    private const val MISSING = 2

    @Volatile
    private var state = UNKNOWN
    private val warmStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun ensureLoaded(): Boolean {
        if (state == UNKNOWN) {
            synchronized(this) {
                if (state == UNKNOWN) {
                    state = try {
                        System.loadLibrary("yfeellm")
                        READY
                    } catch (t: Throwable) {
                        lastLoadError = t.message ?: t.javaClass.simpleName
                        MISSING
                    }
                }
            }
        }
        return state == READY
    }

    /**
     * Loads the native library (blocking, once) and returns [available]. Call it once from a background thread
     * (AiEngine), never from the main thread.
     */
    fun warmUp(): Boolean = ensureLoaded()

    /** True when [warmUp] has finished (so [available] is final). */
    val availabilityChecked: Boolean get() = state != UNKNOWN

    /**
     * True when libyfeellm.so was found and loaded (false e.g. on 32-bit or x86 devices and in builds without
     * llama.cpp). Does not load anything on the calling thread: before the first check it returns false and starts
     * [warmUp] in the background; use [availabilityChecked] to tell "not checked yet" from "missing".
     */
    val available: Boolean
        get() {
            when (state) {
                READY -> return true
                MISSING -> return false
            }
            if (warmStarted.compareAndSet(false, true)) {
                try {
                    Thread({ ensureLoaded() }, "yfeellm-warmup").apply { isDaemon = true }.start()
                } catch (t: Throwable) {
                    warmStarted.set(false)
                }
            }
            return false
        }

    // JNI contract (names are fixed by the native library).
    external fun nativeLoad(path: String, nCtx: Int, nThreads: Int): Boolean
    external fun nativeUnload()
    external fun nativeIsLoaded(): Boolean
    external fun nativeChat(
        roles: Array<String>, contents: Array<String>, maxTokens: Int, temperature: Float, topP: Float,
        topK: Int, repeatPenalty: Float, cb: TokenCallback,
    ): String
    external fun nativeComplete(
        prompt: String, maxTokens: Int, temperature: Float, topP: Float, topK: Int, repeatPenalty: Float,
        stops: Array<String>, cb: TokenCallback,
    ): String
    external fun nativeCancel()
    external fun nativeResetCancel()
    external fun nativeSetBackendDir(dir: String)
    external fun nativeLastError(): String
    external fun nativeSysInfo(): String

    @Volatile
    private var wrapperError: String = ""

    private fun fail(t: Throwable) {
        wrapperError = t.message ?: t.javaClass.simpleName
    }

    // The callback must never throw into native code: an exception means "stop".
    private fun callback(onToken: (String) -> Boolean) = TokenCallback { piece ->
        try {
            onToken(piece)
        } catch (t: Throwable) {
            fail(t)
            false
        }
    }

    /** Loads a GGUF model (replaces the loaded one). Blocking: call from a background thread. */
    fun load(path: String, nCtx: Int, nThreads: Int): Boolean {
        if (!ensureLoaded()) return false
        wrapperError = ""
        return try {
            nativeLoad(path, nCtx, nThreads)
        } catch (t: Throwable) {
            fail(t); false
        }
    }

    fun unload() {
        if (!ensureLoaded()) return
        try {
            nativeUnload()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    fun isLoaded(): Boolean {
        if (!ensureLoaded()) return false
        return try {
            nativeIsLoaded()
        } catch (t: Throwable) {
            fail(t); false
        }
    }

    /**
     * Chat with the model's own template. [messages] are (role, text) pairs, roles: system / user / assistant.
     * Pieces are streamed to [onToken] (complete UTF-8 characters only); the whole answer is returned.
     * On overflow the oldest message pairs are dropped natively. Empty result and a non-empty [lastError] mean a failure.
     */
    fun chat(messages: List<Pair<String, String>>, params: GenParams = GenParams(), onToken: (String) -> Boolean): String {
        if (!ensureLoaded()) return ""
        wrapperError = ""
        return try {
            nativeChat(
                Array(messages.size) { messages[it].first },
                Array(messages.size) { messages[it].second },
                params.maxTokens, params.temperature, params.topP, params.topK, params.repeatPenalty,
                callback(onToken),
            )
        } catch (t: Throwable) {
            fail(t); ""
        }
    }

    /**
     * Raw completion (for fill-in-the-middle). Special tokens in [prompt] are parsed. Generation ends at the end of
     * the model's answer, at maxTokens, or at one of [stops] (the stop text itself is not returned).
     */
    fun complete(prompt: String, stops: List<String>, params: GenParams = GenParams(), onToken: (String) -> Boolean): String {
        if (!ensureLoaded()) return ""
        wrapperError = ""
        return try {
            nativeComplete(
                prompt, params.maxTokens, params.temperature, params.topP, params.topK, params.repeatPenalty,
                stops.toTypedArray(), callback(onToken),
            )
        } catch (t: Throwable) {
            fail(t); ""
        }
    }

    /** Stops the running generation (or the model load). Safe from any thread, never blocks. */
    fun cancel() {
        if (!ensureLoaded()) return
        try {
            nativeCancel()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    /**
     * Clears the sticky cancel flag. Call before every new user request (chat/complete), not between automatic
     * retries of one request (e.g. after a context overflow). Without it a [cancel] pressed earlier stops the request.
     */
    fun resetCancel() {
        if (!ensureLoaded()) return
        try {
            nativeResetCancel()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    /**
     * Folder with libggml-cpu-*.so (pass applicationInfo.nativeLibraryDir). Call before the first [load] / [sysInfo];
     * later calls have no effect. Without it the folder of libyfeellm.so is used.
     */
    fun setBackendDir(path: String) {
        if (!ensureLoaded()) return
        try {
            nativeSetBackendDir(path)
        } catch (t: Throwable) {
            fail(t)
        }
    }

    /** True when the last [load] ended because of [cancel]/[unload] (Stop while loading): not a load error. */
    fun wasCancelled(): Boolean = lastError() == CANCELLED

    /** Text of the last error (native, or why the library is unavailable); empty if the last call went well. */
    fun lastError(): String {
        if (!ensureLoaded()) return lastLoadError
        val native = try {
            nativeLastError()
        } catch (t: Throwable) {
            fail(t); ""
        }
        return if (native.isNotEmpty()) native else wrapperError
    }

    /** CPU features and the loaded model, for diagnostics. */
    fun sysInfo(): String {
        if (!ensureLoaded()) return "unavailable: $lastLoadError"
        return try {
            nativeSysInfo()
        } catch (t: Throwable) {
            fail(t); ""
        }
    }
}
