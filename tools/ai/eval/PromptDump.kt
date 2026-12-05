// YfeeCode: prompt builder for the local evaluation. Developer: @yfeeeee
//
// Reads tasks.json and prints JSONL: for every task the exact messages / FIM prompt that the app sends to the
// model (it calls the same Prompts / AiLogic functions as AiEngine, AiActions and ChatScreen), plus the GenSpec.
// The system prompt stays in one place: Prompts.kt. Compiled together with Prompts.kt, AiLogic.kt and Lang.kt
// by build_promptdump.sh (embedded Kotlin compiler from Gradle).
//
// Usage: PromptDump <tasks.json> [nCtx=4096]
import dev.yfeeeee.yfeecode.Lang
import dev.yfeeeee.yfeecode.ai.AiLogic
import dev.yfeeeee.yfeecode.ai.GenSpec
import dev.yfeeeee.yfeecode.ai.Prompts
import java.io.File

// ---- minimal JSON reader ----
private class JsonReader(private val s: String) {
    var i = 0
    private fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
    fun value(): Any? {
        ws()
        require(i < s.length) { "unexpected end of JSON" }
        return when (val c = s[i]) {
            '{' -> {
                i++; val m = LinkedHashMap<String, Any?>(); ws()
                if (s[i] == '}') { i++; return m }
                while (true) {
                    ws(); val k = str(); ws(); require(s[i] == ':') { "expected ':' at $i" }; i++
                    m[k] = value(); ws()
                    if (s[i] == ',') { i++; continue }
                    require(s[i] == '}') { "expected '}' at $i" }; i++; return m
                }
                @Suppress("UNREACHABLE_CODE") m
            }
            '[' -> {
                i++; val l = ArrayList<Any?>(); ws()
                if (s[i] == ']') { i++; return l }
                while (true) {
                    l.add(value()); ws()
                    if (s[i] == ',') { i++; continue }
                    require(s[i] == ']') { "expected ']' at $i" }; i++; return l
                }
                @Suppress("UNREACHABLE_CODE") l
            }
            '"' -> str()
            't' -> { i += 4; true }
            'f' -> { i += 5; false }
            'n' -> { i += 4; null }
            else -> {
                val st = i
                while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
                require(i > st) { "bad JSON char '$c' at $st" }
                s.substring(st, i).toDouble()
            }
        }
    }
    private fun str(): String {
        require(s[i] == '"') { "expected string at $i" }; i++
        val sb = StringBuilder()
        while (s[i] != '"') {
            val c = s[i++]
            if (c != '\\') { sb.append(c); continue }
            when (val e = s[i++]) {
                'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                else -> sb.append(e)
            }
        }
        i++
        return sb.toString()
    }
}

private fun jstr(x: String): String {
    val sb = StringBuilder("\"")
    for (c in x) when {
        c == '"' -> sb.append("\\\"")
        c == '\\' -> sb.append("\\\\")
        c == '\n' -> sb.append("\\n")
        c == '\r' -> sb.append("\\r")
        c == '\t' -> sb.append("\\t")
        c < ' ' -> sb.append(String.format("\\u%04x", c.code))
        else -> sb.append(c)
    }
    return sb.append('"').toString()
}

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.map(k: String): Map<String, Any?>? = this[k] as? Map<String, Any?>
private fun Map<String, Any?>.s(k: String): String = (this[k] as? String) ?: ""

private fun lang(name: String): Lang = when (name.lowercase()) {
    "python", "py" -> Lang.PYTHON
    "js", "javascript" -> Lang.JS
    "html" -> Lang.HTML
    "css" -> Lang.CSS
    "cpp", "c++" -> Lang.CPP
    "csharp", "c#" -> Lang.CSHARP
    else -> Lang.TEXT
}

private fun specJson(g: GenSpec) =
    "{\"maxTokens\":${g.maxTokens},\"temperature\":${g.temperature},\"topP\":${g.topP},\"topK\":${g.topK},\"repeatPenalty\":${g.repeatPenalty}}"

fun main(args: Array<String>) {
    require(args.isNotEmpty()) { "usage: PromptDump <tasks.json> [nCtx]" }
    val nCtx = args.getOrNull(1)?.toInt() ?: 4096
    @Suppress("UNCHECKED_CAST")
    val tasks = JsonReader(File(args[0]).readText()).value() as List<Map<String, Any?>>
    val out = StringBuilder()
    for (t in tasks) {
        val id = t.s("id")
        val kind = t.s("kind")
        val lg = lang(t.s("lang"))
        var spec: GenSpec
        var msgs: List<Pair<String, String>>? = null
        var fimPrompt: String? = null
        when (kind) {
            "chat" -> {
                // как AiChat.send: system (с файлом или без) + история + вопрос
                spec = Prompts.CHAT
                val f = t.map("file")
                val system = if (f != null) Prompts.withFileContext(f.s("name"), lang(f.s("lang")), f.s("code"), nCtxFileChars(nCtx), t.s("prompt")) else Prompts.systemFor(t.s("prompt"), lg)
                val hist = ArrayList<Pair<String, String>>()
                hist.add("system" to system)
                @Suppress("UNCHECKED_CAST")
                for (h in (t["history"] as? List<List<String>>) ?: emptyList()) hist.add(h[0] to h[1])
                hist.add("user" to t.s("prompt"))
                msgs = hist
            }
            "edit" -> {
                val code = t.s("code")
                val err = t["error"] as? String
                when (t.s("action")) {
                    "fix" -> { spec = Prompts.EDIT; msgs = Prompts.fix(lg, code, err) }
                    "optimize" -> { spec = Prompts.EDIT; msgs = Prompts.optimize(lg, code) }
                    "comment" -> { spec = Prompts.EDIT; msgs = Prompts.comment(lg, code) }
                    "tests" -> { spec = Prompts.EDIT; msgs = Prompts.tests(lg, code) }
                    "explain" -> { spec = Prompts.EXPLAIN; msgs = Prompts.explain(lg, code) }
                    else -> error("task $id: unknown action '${t.s("action")}'")
                }
            }
            "generate" -> { spec = Prompts.PAGE; msgs = Prompts.generate(t.s("prompt"), lg) }
            "fim" -> { spec = Prompts.fimSpec(nCtx); fimPrompt = Prompts.fim(t.s("prefix"), t.s("suffix")) }
            else -> error("task $id: unknown kind '$kind'")
        }
        val sb = StringBuilder("{\"id\":${jstr(id)},")
        if (msgs != null) {
            // как AiEngine.chat: подрезка истории под бюджет окна
            val budget = (nCtx - spec.maxTokens - 64).coerceAtLeast(256)
            val fitted = AiLogic.fitLast(AiLogic.trimHistory(msgs, budget), budget)
            sb.append("\"mode\":\"chat\",\"messages\":[")
            sb.append(fitted.joinToString(",") { "{\"role\":${jstr(it.first)},\"content\":${jstr(it.second)}}" })
            sb.append("],\"prompt\":\"\",\"stops\":[],")
        } else {
            sb.append("\"mode\":\"complete\",\"messages\":[],\"prompt\":${jstr(fimPrompt!!)},")
            sb.append("\"stops\":[${Prompts.fimStops(nCtx).joinToString(",") { jstr(it) }}],")
        }
        sb.append("\"gen\":${specJson(spec)}}")
        out.append(sb).append('\n')
    }
    System.out.write(out.toString().toByteArray(Charsets.UTF_8))
    System.out.flush()
}

/** Тот же расчёт, что AiEngine.fileContextChars (там он зависит от nCtx). */
private fun nCtxFileChars(nCtx: Int): Int = if (nCtx <= 2048) 2000 else 4500
