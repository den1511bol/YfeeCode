// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Chat with a model running on the PC (or another phone) over the local network:
 * OpenAI-compatible /v1/chat/completions with SSE streaming — Ollama, LM Studio, LocalAI, llama-server.
 * Runs on the caller thread (AiEngine executor); [onPiece] returns false to stop.
 */
object PcClient {

    /** Normalises the user-typed address: adds http:// and /v1 if missing. */
    fun baseUrl(raw: String): String {
        var u = raw.trim().trimEnd('/')
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        if (!u.endsWith("/v1")) u += "/v1"
        return u
    }

    /** Quick reachability check: GET /v1/models. Returns error text or null. */
    fun test(rawUrl: String): String? {
        val base = baseUrl(rawUrl)
        if (base.isEmpty()) return "Укажи адрес, например 192.168.1.10:11434"
        return try {
            val c = (URL("$base/models").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000; readTimeout = 4000; requestMethod = "GET"
            }
            val code = c.responseCode
            c.disconnect()
            if (code in 200..299) null else "Сервер ответил кодом $code"
        } catch (e: Throwable) {
            "Не достучался до ПК: " + (e.message ?: e.javaClass.simpleName) + ". Проверь адрес, одну Wi-Fi сеть и что сервер слушает сеть (Ollama: OLLAMA_HOST=0.0.0.0)."
        }
    }

    /**
     * Streaming chat. Returns the full text; on failure throws with a readable message.
     * [cancelled] is polled between chunks.
     */
    fun chat(
        rawUrl: String,
        model: String,
        messages: List<Pair<String, String>>,
        spec: GenSpec,
        cancelled: () -> Boolean,
        onPiece: (String) -> Unit
    ): String {
        val base = baseUrl(rawUrl)
        val body = JSONObject().apply {
            put("model", model.ifBlank { "default" })
            put("stream", true)
            put("temperature", spec.temperature.toDouble())
            put("top_p", spec.topP.toDouble())
            put("max_tokens", spec.maxTokens)
            put("messages", JSONArray().apply {
                for ((role, text) in messages) put(JSONObject().put("role", role).put("content", text))
            })
        }
        val c = (URL("$base/chat/completions").openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 180000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
        }
        c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        if (code !in 200..299) {
            val err = try { c.errorStream?.bufferedReader()?.readText()?.take(300) } catch (_: Throwable) { null }
            throw RuntimeException("ПК-сервер ответил кодом $code" + (if (!err.isNullOrBlank()) ": $err" else ""))
        }
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { r ->
            while (true) {
                if (cancelled()) break
                val line = r.readLine() ?: break
                val t = line.trim()
                if (!t.startsWith("data:")) continue
                val data = t.removePrefix("data:").trim()
                if (data == "[DONE]") break
                try {
                    val delta = JSONObject(data).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                    val piece = delta?.optString("content").orEmpty()
                    if (piece.isNotEmpty()) { sb.append(piece); onPiece(piece) }
                } catch (_: Throwable) { }
            }
        }
        return sb.toString()
    }
}
