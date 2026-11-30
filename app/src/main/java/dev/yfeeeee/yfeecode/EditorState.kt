// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

class EditorState(val file: File, initial: String, val autoTag: Boolean = true, val smartBackspace: Boolean = false) {
    var text by mutableStateOf(initial)
        private set
    var cursor by mutableStateOf(0)
        private set
    var dirty by mutableStateOf(false)
        private set
    var autoFix by mutableStateOf(true)
    val lang = Lang.fromName(file.name)

    var anchor by mutableStateOf<Int?>(null)
        private set
    var selectMode by mutableStateOf(false)
        private set
    val hasSel: Boolean get() = anchor != null && anchor != cursor
    val selStart: Int get() = minOf(anchor ?: cursor, cursor)
    val selEnd: Int get() = maxOf(anchor ?: cursor, cursor)
    val selectedText: String get() = if (hasSel && selEnd <= text.length) text.substring(selStart, selEnd) else ""

    fun toggleSelect() {
        selectMode = !selectMode
        anchor = if (selectMode) cursor else null
    }
    fun selectAll() { selectMode = true; anchor = 0; cursor = text.length }
    private fun afterMove() { if (!selectMode) anchor = null }
    fun clearSel() { anchor = null; selectMode = false }

    fun deleteSel() {
        if (!hasSel) return
        snapshot()
        val a = selStart
        set(text.removeRange(a, selEnd), a)
        clearSel()
    }

    fun selectWordAt(off: Int) {
        val o = off.coerceIn(0, text.length)
        var a = o
        var b = o
        while (a > 0 && isWordCh(text[a - 1])) a--
        while (b < text.length && isWordCh(text[b])) b++
        if (a == b) return
        selectMode = false
        anchor = a
        cursor = b
    }

    fun cutSel(): String { val t = selectedText; deleteSel(); return t }

    // line helpers
    fun toggleComment() {
        val prefix = when (lang) { Lang.PYTHON -> "# "; Lang.CSS -> return; Lang.HTML -> return; else -> "// " }
        val (ls, le) = blockRange()
        val lines = text.substring(ls, le).split("\n")
        val all = lines.all { it.isBlank() || it.trimStart().startsWith(prefix.trim()) }
        val out = lines.joinToString("\n") { l ->
            if (l.isBlank()) l
            else if (all) { val i = l.indexOf(prefix.trim()); l.removeRange(i, i + prefix.trim().length + (if (l.startsWith(" ", i + prefix.trim().length)) 1 else 0)) }
            else { val n = l.length - l.trimStart().length; l.substring(0, n) + prefix + l.substring(n) }
        }
        snapshot(); set(text.substring(0, ls) + out + text.substring(le), cursor); anchor = null
    }

    fun duplicateLine() {
        val ls = lineStartOf(cursor)
        val le = lineEndOf(cursor)
        val line = text.substring(ls, le)
        snapshot(); set(text.substring(0, le) + "\n" + line + text.substring(le), cursor + line.length + 1)
    }

    /** Moves the current line up (dir=-1) or down (dir=1). Developer: @yfeeeee */
    fun moveLine(dir: Int) {
        val ls = lineStartOf(cursor)
        val le = lineEndOf(cursor)
        val col = cursor - ls
        if (dir < 0) {
            if (ls == 0) return
            val ps = text.lastIndexOf('\n', ls - 2) + 1
            val prev = text.substring(ps, ls - 1)
            val cur = text.substring(ls, le)
            snapshot(); set(text.substring(0, ps) + cur + "\n" + prev + text.substring(le), ps + col.coerceAtMost(cur.length))
        } else {
            if (le >= text.length) return
            val ne = text.indexOf('\n', le + 1).let { if (it < 0) text.length else it }
            val next = text.substring(le + 1, ne)
            val cur = text.substring(ls, le)
            snapshot(); set(text.substring(0, ls) + next + "\n" + cur + text.substring(ne), ls + next.length + 1 + col.coerceAtMost(cur.length))
        }
        anchor = null
    }

    fun goToLine(n: Int) {
        val lines = text.split("\n")
        val k = (n - 1).coerceIn(0, lines.size - 1)
        cursor = lines.take(k).sumOf { it.length + 1 }; afterMove()
    }

    // search / replace
    fun findNext(q: String, from: Int = cursor, ignoreCase: Boolean = true): Boolean {
        if (q.isEmpty()) return false
        var i = text.indexOf(q, from, ignoreCase)
        if (i < 0) i = text.indexOf(q, 0, ignoreCase)
        if (i < 0) return false
        selectMatch(i, q.length)
        return true
    }
    fun findPrev(q: String, ignoreCase: Boolean = true): Boolean {
        if (q.isEmpty()) return false
        val from = (if (hasSel) selStart else cursor) - 1
        var i = if (from >= 0) text.lastIndexOf(q, from, ignoreCase) else -1
        if (i < 0) i = text.lastIndexOf(q, text.length, ignoreCase)
        if (i < 0) return false
        selectMatch(i, q.length)
        return true
    }
    private fun selectMatch(start: Int, length: Int) { anchor = start; cursor = start + length; selectMode = false }
    fun countMatches(q: String, ignoreCase: Boolean = true): Int {
        if (q.isEmpty()) return 0
        var n = 0; var i = text.indexOf(q, 0, ignoreCase)
        while (i >= 0 && n < 100000) { n++; i = text.indexOf(q, i + q.length, ignoreCase) }
        return n
    }
    fun replaceCurrent(q: String, r: String, ignoreCase: Boolean = true) {
        if (hasSel && selectedText.equals(q, ignoreCase)) {
            snapshot(); val a = selStart
            set(text.substring(0, a) + r + text.substring(selEnd), a + r.length); anchor = null
        }
        findNext(q, cursor, ignoreCase)
    }
    fun replaceAllText(q: String, r: String, ignoreCase: Boolean = true): Int {
        if (q.isEmpty()) return 0
        val rx = if (ignoreCase) Regex(Regex.escape(q), RegexOption.IGNORE_CASE) else Regex(Regex.escape(q))
        return replaceMatches(rx, r)
    }

    /** Replaces every match of [rx] with [r] as one undo step; returns the number of matches. */
    private fun replaceMatches(rx: Regex, r: String): Int {
        val n = rx.findAll(text).count()
        if (n > 0) { snapshot(); set(rx.replace(text) { r }, cursor) }
        return n
    }

    /** Position to return to after [gotoDefinition]. Developer: @yfeeeee */
    var backPos: Int = -1

    /** Jumps to the def/class/function of the word under the cursor. Returns false if not found. */
    fun gotoDefinition(): Boolean {
        var a = cursor; var b = cursor
        while (a > 0 && isWordCh(text[a - 1])) a--
        while (b < text.length && isWordCh(text[b])) b++
        if (a == b) return false
        val w = Regex.escape(text.substring(a, b))
        val rx = Regex("(?m)^[ \\t]*(?:async\\s+def|def|class|function|async\\s+function|(?:public|private|static|protected|internal|void|int|string|bool|auto|const|let|var)\\s+)[^\\n]*?\\b" + w + "\\b")
        val m = rx.find(text) ?: return false
        if (m.range.first <= cursor && cursor <= m.range.last + 1) return false
        backPos = cursor
        val at = text.indexOf(text.substring(a, b), m.range.first)
        moveTo(if (at >= 0) at else m.range.first)
        return true
    }

    /** Renames a whole word everywhere (variable/function rename); does not touch longer words. Developer: @yfeeeee */
    fun renameWord(q: String, r: String, ignoreCase: Boolean = false): Int {
        if (q.isEmpty()) return 0
        val rx = Regex("(?<![A-Za-z0-9_])" + Regex.escape(q) + "(?![A-Za-z0-9_])", if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
        return replaceMatches(rx, r)
    }

    private val undo = ArrayDeque<Pair<String, Int>>()
    private val redo = ArrayDeque<Pair<String, Int>>()

    val lineIndex: Int get() = text.substring(0, cursor).count { it == '\n' }

    private fun snapshot() {
        undo.addLast(text to cursor)
        if (undo.size > 200) undo.removeFirst()
        redo.clear()
    }

    private fun set(t: String, c: Int) { text = t; cursor = c.coerceIn(0, t.length); anchor = anchor?.coerceIn(0, t.length); dirty = true }

    /** Start offset of the line containing [at]. */
    private fun lineStartOf(at: Int): Int = text.lastIndexOf('\n', at - 1) + 1

    /** End offset (position of '\n' or text end) of the line containing [at]. */
    private fun lineEndOf(at: Int): Int = text.indexOf('\n', at).let { if (it < 0) text.length else it }

    fun moveTo(c: Int) { cursor = c.coerceIn(0, text.length); afterMove() }

    fun markSaved() { dirty = false }

    fun replaceAll(t: String) { snapshot(); set(t, minOf(cursor, t.length)) }

    fun insert(s: String) {
        if (hasSel) deleteSel()
        snapshot()
        // paired characters typed from the keyboard row, e.g. "()" -> place cursor in the middle
        if (s.length == 2 && AutoFix.pairs[s[0]] == s[1]) {
            set(text.substring(0, cursor) + s + text.substring(cursor), cursor + 1)
            return
        }
        if (autoFix && s.length == 1 && s[0] in "([{\"'") {
            val c = s[0]
            val close = AutoFix.pairs[c]!!
            val next = text.getOrNull(cursor)
            val prev = text.getOrNull(cursor - 1)
            val nextOk = next == null || next.isWhitespace() || next in ")]}"
            val isQuote = c == '"' || c == '\''
            val prevWord = prev != null && (prev.isLetterOrDigit() || prev == '_')
            val stepOver = isQuote && next == c
            if (nextOk && !stepOver && !(isQuote && prevWord)) {
                set(text.substring(0, cursor) + c + close + text.substring(cursor), cursor + 1)
                return
            }
        }
        if (autoFix && Settings.autoSpace && s.length == 1) {
            val e = AutoSpace.apply(text.substring(0, cursor), text.substring(cursor), s, lang)
            if (e != null) {
                val start = cursor - e.del
                set(text.substring(0, start) + e.ins + text.substring(cursor), start + e.ins.length)
                return
            }
        }
        if (autoFix && s == " ") {
            val before = text.getOrNull(cursor - 1)
            // phone keyboards like to double a space: ignore second space inside a line
            val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
            val onlyIndentBefore = text.substring(lineStart, cursor).isBlank()
            if (before == ' ' && !onlyIndentBefore) { undo.removeLastOrNull(); return }
        }
        if (autoFix && s.length == 1 && s[0] in ")]}\"'" && text.getOrNull(cursor) == s[0]) {
            undo.removeLastOrNull(); cursor += 1; return // step over auto-closed char
        }
        // HTML: typing ">" of an opening tag also writes the closing tag (Developer: @yfeeeee)
        if (autoTag && autoFix && lang == Lang.HTML && s == ">") {
            val before = text.substring(0, cursor)
            val lt = before.lastIndexOf('<')
            if (lt >= 0 && before.indexOf('>', lt) < 0) {
                val tag = before.substring(lt + 1)
                val name = Regex("^[A-Za-z][A-Za-z0-9-]*").find(tag)?.value
                val voidTags = setOf("br", "hr", "img", "input", "meta", "link", "area", "base", "col", "embed", "source", "track", "wbr", "param")
                if (name != null && name.lowercase() !in voidTags && !tag.trimEnd().endsWith("/")) {
                    set(text.substring(0, cursor) + ">" + "</" + name + ">" + text.substring(cursor), cursor + 1)
                    return
                }
            }
        }
        set(text.substring(0, cursor) + s + text.substring(cursor), cursor + s.length)
    }

    fun backspace() {
        if (hasSel) { deleteSel(); return }
        if (cursor == 0) return
        snapshot()
        val prev = text[cursor - 1]
        val next = text.getOrNull(cursor)
        if (smartBackspace && prev == ' ') {
            val ls = text.lastIndexOf('\n', cursor - 1) + 1
            val before = text.substring(ls, cursor)
            if (before.all { it == ' ' }) {
                val n = if (before.length % 4 == 0) 4 else before.length % 4
                set(text.removeRange(cursor - n, cursor), cursor - n); return
            }
        }
        // delete an empty pair together: (|) -> |
        if (next != null && AutoFix.pairs[prev] == next) {
            set(text.removeRange(cursor - 1, cursor + 1), cursor - 1); return
        }
        set(text.removeRange(cursor - 1, cursor), cursor - 1)
    }

    fun enter() {
        if (hasSel) deleteSel()
        snapshot()
        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        var prevLine = text.substring(lineStart, cursor)
        if (autoFix) {
            val cleaned = AutoFix.cleanLine(prevLine)
            if (cleaned != prevLine) {
                text = text.substring(0, lineStart) + cleaned + text.substring(cursor)
                cursor = lineStart + cleaned.length
                prevLine = cleaned
            }
        }
        val indent = if (autoFix) AutoFix.nextIndent(prevLine, lang) else ""
        val nextCh = text.getOrNull(cursor)
        // between braces: { | } -> open a block on its own line
        if (nextCh != null && nextCh in "}])" && prevLine.trimEnd().lastOrNull()?.let { it in "{[(" } == true) {
            val base = indent.dropLast(4)
            val ins = "\n$indent\n$base"
            set(text.substring(0, cursor) + ins + text.substring(cursor), cursor + 1 + indent.length)
        } else {
            set(text.substring(0, cursor) + "\n" + indent + text.substring(cursor), cursor + 1 + indent.length)
        }
    }

    fun tab() { if (hasSel) indentSel() else insert("    ") }

    private fun blockRange(): Pair<Int, Int> {
        val a = if (hasSel) selStart else cursor
        val b = if (hasSel) selEnd else cursor
        return lineStartOf(a) to lineEndOf(b)
    }

    /** Puts [block] in place of text[ls, le) as one undo step and drops the selection. */
    private fun replaceBlock(ls: Int, le: Int, block: String) {
        snapshot()
        set(text.substring(0, ls) + block + text.substring(le), ls + block.length)
        clearSel()
    }

    /** Adds 4 spaces to every line of the selection (or the current line). */
    fun indentSel() {
        val (ls, le) = blockRange()
        val block = text.substring(ls, le).split("\n").joinToString("\n") { if (it.isBlank()) it else "    $it" }
        replaceBlock(ls, le, block)
    }

    /** Removes up to 4 leading spaces from every line of the selection (or the current line). */
    fun dedentSel() {
        val (ls, le) = blockRange()
        val block = text.substring(ls, le).split("\n").joinToString("\n") { l ->
            val n = minOf(4, l.length - l.trimStart(' ').length)
            l.substring(n)
        }
        replaceBlock(ls, le, block)
    }

    fun deleteLine() {
        val ls = lineStartOf(cursor)
        var le = text.indexOf('\n', cursor)
        le = if (le < 0) text.length else le + 1
        snapshot()
        var nt = text.removeRange(ls, le)
        var nc = ls
        if (le == text.length && ls > 0) { nt = nt.dropLast(1); nc = ls - 1 }  // last line: also drop the preceding newline
        set(nt, nc)
        clearSel()
    }

    /** Replaces the word before the cursor; [cursorBack] = how many chars before the end to put the cursor. */
    fun complete(s: Suggestion) {
        var i = cursor
        while (i > 0 && isWordCh(text[i - 1])) i--
        snapshot()
        val nt = text.substring(0, i) + s.insert + text.substring(cursor)
        set(nt, i + s.insert.length - s.cursorBack)
    }

    private fun isWordCh(c: Char) = c.isLetterOrDigit() || c == '_'

    /** Jumps to the start of the previous word. Developer: @yfeeeee */
    fun wordLeft() {
        var i = cursor
        while (i > 0 && !isWordCh(text[i - 1])) i--
        while (i > 0 && isWordCh(text[i - 1])) i--
        cursor = i; afterMove()
    }

    /** Jumps to the end of the next word. */
    fun wordRight() {
        var i = cursor
        while (i < text.length && !isWordCh(text[i])) i++
        while (i < text.length && isWordCh(text[i])) i++
        cursor = i; afterMove()
    }

    fun fileStart() { cursor = 0; afterMove() }
    fun fileEnd() { cursor = text.length; afterMove() }

    fun left() { if (cursor > 0) cursor -= 1; afterMove() }
    fun right() { if (cursor < text.length) cursor += 1; afterMove() }

    fun home() { cursor = lineStartOf(cursor); afterMove() }
    fun end() { cursor = lineEndOf(cursor); afterMove() }

    fun up() { vertical(-1); afterMove() }
    fun down() { vertical(1); afterMove() }

    private fun vertical(d: Int) {
        val lineStart = text.lastIndexOf('\n', cursor - 1) + 1
        val col = cursor - lineStart
        if (d < 0) {
            if (lineStart == 0) { cursor = 0; return }
            val pStart = text.lastIndexOf('\n', lineStart - 2) + 1
            cursor = minOf(pStart + col, lineStart - 1)
        } else {
            val e = text.indexOf('\n', cursor)
            if (e < 0) { cursor = text.length; return }
            val nEnd = text.indexOf('\n', e + 1).let { if (it < 0) text.length else it }
            cursor = minOf(e + 1 + col, nEnd)
        }
    }

    fun undo() {
        val s = undo.removeLastOrNull() ?: return
        restore(s, redo)
    }

    fun redo() {
        val s = redo.removeLastOrNull() ?: return
        restore(s, undo)
    }

    /** Applies a saved (text, cursor) state, pushing the current one onto [other]. */
    private fun restore(s: Pair<String, Int>, other: ArrayDeque<Pair<String, Int>>) {
        other.addLast(text to cursor); text = s.first; cursor = s.second.coerceIn(0, text.length); clearSel(); dirty = true
    }
}
