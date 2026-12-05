// YfeeCode: prompt builder for the local evaluation. Developer: @yfeeeee
//
// Reads tasks.json and prints JSONL: for every task the exact messages / FIM prompt that the app sends to the
// model (it calls the same Prompts / AiLogic functions as AiEngine, AiActions and ChatScreen), plus the GenSpec.
// The system prompt stays in one place: Prompts.kt. Compiled together with Prompts.kt, AiLogic.kt and Lang.kt
// by build_promptdump.sh (embedded Kotlin compiler from Gradle).
//
// Edit tasks mirror AiActions: size limits (editMaxChars/testsMaxChars) and the strict "fits" check; a task the app would
// refuse (TOO_BIG) is not sent to the model: its id goes to the optional refused file and is scored as a failure.
//
// Usage: PromptDump <tasks.json> [nCtx=4096] [refused.txt]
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
    val refused = ArrayList<String>()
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
                val system = if (f != null) Prompts.withFileContext(f.s("name"), lang(f.s("lang")), f.s("code"), Prompts.fileContextChars(nCtx), t.s("prompt"), nCtx) else Prompts.chatSystem(t.s("prompt"), lg, nCtx)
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
                val action = t.s("action")
                // как AiActions: номер строки в ошибке только без выделения; здесь ошибка передаётся, если задана в задаче
                val errLen = if (action == "fix") (err?.take(200)?.length ?: 0) else 0
                spec = if (action == "explain") Prompts.EXPLAIN else Prompts.EDIT
                var tooBig = false
                when (action) {
                    "fix", "optimize", "comment" -> if (code.length + errLen > Prompts.editMaxChars(nCtx)) tooBig = true
                    "tests" -> if (code.length > Prompts.testsMaxChars(nCtx)) tooBig = true
                }
                msgs = when (action) {
                    "fix" -> Prompts.fix(lg, code, err?.take(200), nCtx)
                    "optimize" -> Prompts.optimize(lg, code, nCtx)
                    "comment" -> Prompts.comment(lg, code, nCtx)
                    "tests" -> Prompts.tests(lg, code, nCtx)
                    "explain" -> Prompts.explain(lg, code, Prompts.explainChars(nCtx), nCtx)
                    else -> error("task $id: unknown action '$action'")
                }
                // strict-режим AiEngine.chat: правки не режутся, а отклоняются
                if (action != "explain" && !AiLogic.fits(msgs, promptBudget(spec, nCtx))) tooBig = true
                if (tooBig) { refused.add(id); continue }
            }
            "generate" -> { spec = Prompts.forCtx(Prompts.PAGE, nCtx); msgs = Prompts.generate(t.s("prompt"), lg, nCtx = nCtx) }
            "fim" -> { spec = Prompts.fimSpec(nCtx); fimPrompt = Prompts.fim(t.s("prefix"), t.s("suffix")) }
            else -> error("task $id: unknown kind '$kind'")
        }
        val sb = StringBuilder("{\"id\":${jstr(id)},")
        if (msgs != null) {
            // как AiEngine.chat: подрезка истории под бюджет окна
            val budget = promptBudget(spec, nCtx)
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
    args.getOrNull(2)?.let { File(it).writeText(refused.joinToString("\n")) }
    System.out.write(out.toString().toByteArray(Charsets.UTF_8))
    System.out.flush()
}

/** Тот же расчёт, что AiEngine.promptBudget. */
private fun promptBudget(spec: GenSpec, nCtx: Int): Int = (nCtx - spec.maxTokens - 64).coerceAtLeast(256)
