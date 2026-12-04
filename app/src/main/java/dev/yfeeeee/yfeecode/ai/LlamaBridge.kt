// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

/** Receives the generated text piece by piece. Return false to stop the generation. */
fun interface TokenCallback {
    fun onToken(piece: String): Boolean
}

/**
 * JNI bridge to llama.cpp (libyfeellm.so, arm64-v8a only).
 *
 * The library is loaded lazily on the first access to this object (never at application start) and any failure is
 * caught: [available] becomes false and [lastLoadError] explains why. All wrappers (load, unload, isLoaded, chat,
 * complete, cancel, lastError, sysInfo) check [available] and never throw. The raw `native*` functions are the JNI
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

    /** True when libyfeellm.so was found and loaded (false e.g. on 32-bit or x86 devices and in builds without llama.cpp). */
    val available: Boolean = try {
        System.loadLibrary("yfeellm")
        true
    } catch (t: Throwable) {
        lastLoadError = t.message ?: t.javaClass.simpleName
        false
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
        if (!available) return false
        wrapperError = ""
        return try {
            nativeLoad(path, nCtx, nThreads)
        } catch (t: Throwable) {
            fail(t); false
        }
    }

    fun unload() {
        if (!available) return
        try {
            nativeUnload()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    fun isLoaded(): Boolean {
        if (!available) return false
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
        if (!available) return ""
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
        if (!available) return ""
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
        if (!available) return
        try {
            nativeCancel()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    /** Text of the last error (native, or why the library is unavailable); empty if the last call went well. */
    fun lastError(): String {
        if (!available) return lastLoadError
        val native = try {
            nativeLastError()
        } catch (t: Throwable) {
            fail(t); ""
        }
        return if (native.isNotEmpty()) native else wrapperError
    }

    /** CPU features and the loaded model, for diagnostics. */
    fun sysInfo(): String {
        if (!available) return "unavailable: $lastLoadError"
        return try {
            nativeSysInfo()
        } catch (t: Throwable) {
            fail(t); ""
        }
    }
}
