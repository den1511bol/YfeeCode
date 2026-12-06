// YfeeCode — developer: @yfeeeee
// Pure-logic check of LivePreview (compiled standalone with kotlin-compiler-embeddable, see run_test.sh).
import dev.yfeeeee.yfeecode.LivePreview as LP

var fails = 0
var total = 0
fun check(n: String, c: Boolean) { total++; if (!c) { fails++; println("FAIL: $n") } }

class FakeHost : LP.Host {
    var syntax: String? = null
    var running = false
    var auto = true
    var failStart = false
    var starts = 0
    var kills = 0
    var processes = 0
    var maxProcesses = 0
    var lastText = ""
    var syntaxCalls = 0
    override fun syntaxError(text: String): String? { syntaxCalls++; return syntax }
    override fun canAutoLaunch() = auto
    override fun start(text: String): Boolean {
        if (failStart) return false
        if (running) { kills++; processes-- } // restart = kill + new
        processes++; running = true; starts++; lastText = text
        if (processes > maxProcesses) maxProcesses = processes
        return true
    }
}

var now = 0L
fun lp(h: FakeHost, on: Boolean = true, sec: Int = 10): LP {
    now = 1_000L
    val p = LP(h) { now }
    p.enabled = on
    p.intervalSec = sec
    return p
}

fun main() {
    // interval range
    check("coerce low", LP.coerceInterval(0) == 3)
    check("coerce high", LP.coerceInterval(999) == 120)
    check("coerce mid", LP.coerceInterval(10) == 10)
    val pi = LP(FakeHost()) { 0L }
    check("default interval 10", pi.intervalSec == 10)
    pi.intervalSec = 1; check("setter low", pi.intervalSec == 3)
    pi.intervalSec = 500; check("setter high", pi.intervalSec == 120)

    // hash
    check("hash equal", LP.hash("abc") == LP.hash("abc"))
    check("hash differ", LP.hash("abc") != LP.hash("abd"))
    check("hash empty vs a", LP.hash("") != LP.hash("a"))

    // pygame detection
    check("import pygame", LP.isPygameSource("import pygame\nprint(1)"))
    check("import pygame as pg", LP.isPygameSource("import sys\nimport pygame as pg"))
    check("from pygame", LP.isPygameSource("from pygame import draw"))
    check("from pygame.locals", LP.isPygameSource("from pygame.locals import *"))
    check("import os, pygame", LP.isPygameSource("import os, pygame"))
    check("indented import", LP.isPygameSource("def f():\n    import pygame"))
    check("no pygame", !LP.isPygameSource("import os\nprint('pygame')"))
    check("comment", !LP.isPygameSource("# import pygame"))
    check("pygamex", !LP.isPygameSource("import pygamex"))
    check("empty", !LP.isPygameSource(""))
    check("import pgame", LP.isPygameSource("import pgame\nprint(1)"))
    check("from pgame", LP.isPygameSource("from pgame import Game, Scene"))
    check("pgamex", !LP.isPygameSource("import pgamex"))

    // baseline: opening a file is not an edit
    run {
        val h = FakeHost(); val p = lp(h)
        p.onTextChanged("a")
        now += 60_000
        check("baseline idle", p.tick() == LP.Result.IDLE && h.starts == 0)
    }

    // debounce: restart only after the pause, timer resets on every edit
    run {
        val h = FakeHost(); val p = lp(h, sec = 10)
        p.onTextChanged("a")
        now += 1000; p.onTextChanged("ab")
        now += 9000
        check("waits before pause", p.tick() == LP.Result.WAITING && h.starts == 0)
        now += 5000; p.onTextChanged("abc") // timer reset
        now += 9000
        check("timer reset by edit", p.tick() == LP.Result.WAITING && h.starts == 0)
        now += 1000
        check("starts after pause", p.tick() == LP.Result.STARTED && h.starts == 1 && h.lastText == "abc")
        now += 60_000
        check("no repeat without change", p.tick() == LP.Result.IDLE && h.starts == 1)
    }

    // disabled: nothing happens; enabling alone does not start
    run {
        val h = FakeHost(); val p = lp(h, on = false)
        p.onTextChanged("a"); p.onTextChanged("b")
        now += 100_000
        check("disabled idle", p.tick() == LP.Result.IDLE && h.starts == 0)
        p.enabled = true
        check("enabled later: start for the pending edit", p.tick() == LP.Result.STARTED && h.starts == 1)
    }

    // hash: edit and undo = no restart
    run {
        val h = FakeHost(); val p = lp(h)
        p.onTextChanged("print(1)")
        now += 100_000
        p.onTextChanged("print(12)")
        now += 100
        p.onTextChanged("print(1)")
        now += 100_000
        check("undo = same hash, no restart", p.tick() == LP.Result.IDLE && h.starts == 0)
    }

    // same text again after a run: no restart
    run {
        val h = FakeHost(); val p = lp(h)
        p.onTextChanged("x=1")
        p.onTextChanged("x=2")
        now += 11_000
        check("first run", p.tick() == LP.Result.STARTED && h.starts == 1)
        p.onTextChanged("x=2")
        now += 11_000
        check("same text, no run", p.tick() == LP.Result.IDLE && h.starts == 1)
        p.onTextChanged("x=3"); p.onTextChanged("x=2")
        now += 11_000
        check("back to last run text", p.tick() == LP.Result.IDLE && h.starts == 1)
    }

    // one process: restarts are kill + new, never two processes, no queue
    run {
        val h = FakeHost(); val p = lp(h)
        p.onTextChanged("a")
        for (i in 1..5) {
            p.onTextChanged("a" + i)
            now += 11_000
            check("restart $i", p.tick() == LP.Result.STARTED)
        }
        check("5 starts", h.starts == 5)
        check("4 kills (first start had no process)", h.kills == 4)
        check("max one process", h.maxProcesses == 1 && h.processes == 1)
        // many edits and many ticks inside one pause: still one start
        val before = h.starts
        for (i in 1..50) { p.onTextChanged("b" + i); now += 100; p.tick() }
        check("no starts inside the pause", h.starts == before)
        now += 11_000
        p.tick(); p.tick(); p.tick()
        check("one start for the burst", h.starts == before + 1 && h.lastText == "b50")
        check("still one process", h.maxProcesses == 1)
    }

    // syntax error: no start, error kept, previous process untouched, fixed text starts
    run {
        val h = FakeHost(); val p = lp(h)
        p.onTextChanged("ok")
        p.onTextChanged("ok2")
        now += 11_000
        check("first ok", p.tick() == LP.Result.STARTED && h.processes == 1)
        h.syntax = "3|ожидается «:»"
        p.onTextChanged("def f(")
        now += 11_000
        check("syntax stops start", p.tick() == LP.Result.SYNTAX_ERROR && h.starts == 1 && h.processes == 1)
        check("error available", p.error == "3|ожидается «:»")
        now += 60_000
        val calls = h.syntaxCalls
        check("no repeated check of same text", p.tick() == LP.Result.IDLE && h.syntaxCalls == calls)
        h.syntax = null
        p.onTextChanged("def f(): pass")
        check("error cleared on edit", p.error == null)
        now += 11_000
        check("fixed text starts", p.tick() == LP.Result.STARTED && h.starts == 2)
    }

    // fallback: no split screen. No process: banner only. Running process: restart.
    run {
        val h = FakeHost(); h.auto = false; val p = lp(h)
        p.onTextChanged("a"); p.onTextChanged("b")
        now += 11_000
        check("offer instead of start", p.tick() == LP.Result.OFFER && h.starts == 0 && p.offer)
        now += 60_000
        check("offer is not repeated", p.tick() == LP.Result.IDLE && p.offer)
        check("manual run from the banner", p.runNow("b") == LP.Result.STARTED && h.starts == 1 && !p.offer)
        p.onTextChanged("c")
        now += 11_000
        check("preview alive in background, no split: banner, no start", p.tick() == LP.Result.OFFER && h.starts == 1 && h.kills == 0 && p.offer)
        h.auto = true
        p.onTextChanged("c2")
        now += 11_000
        check("split screen: refresh by timer", p.tick() == LP.Result.STARTED && h.starts == 2 && h.kills == 1)
        p.onTextChanged("d")
        p.onStopped()
        check("onStopped hides banner", !p.offer)
    }
    run {
        val h = FakeHost(); h.auto = false; val p = lp(h)
        p.onTextChanged("a"); p.onTextChanged("b")
        now += 11_000
        p.tick()
        p.onTextChanged("a")
        check("banner gone when text is back", !p.offer)
    }

    // failed start: text is kept, no loop of retries, next edit tries again
    run {
        val h = FakeHost(); h.failStart = true; val p = lp(h)
        p.onTextChanged("a"); p.onTextChanged("b")
        now += 11_000
        check("failed start", p.tick() == LP.Result.FAILED && p.failure != null)
        now += 60_000
        check("no retry loop", p.tick() == LP.Result.IDLE && h.starts == 0)
        h.failStart = false
        p.onTextChanged("c")
        now += 11_000
        check("next edit retries", p.tick() == LP.Result.STARTED && h.starts == 1 && p.failure == null)
    }

    // runNow: ignores switch and pause, checks syntax first
    run {
        val h = FakeHost(); val p = lp(h, on = false)
        p.onTextChanged("a")
        check("runNow without switch", p.runNow("a") == LP.Result.STARTED && h.starts == 1)
        h.syntax = "1|x"
        check("runNow syntax error", p.runNow("(") == LP.Result.SYNTAX_ERROR && h.starts == 1)
        h.syntax = null
        h.failStart = true
        check("runNow failure", p.runNow("a2") == LP.Result.FAILED)
    }

    // host exception counts as failure
    run {
        val h = object : LP.Host {
            override fun syntaxError(text: String): String? = null
            override fun canAutoLaunch() = true
            override fun start(text: String): Boolean = throw RuntimeException("boom")
        }
        val p = lp(FakeHost()).let { LP(h) { now }.also { q -> q.enabled = true; q.intervalSec = 3 } }
        p.onTextChanged("a"); p.onTextChanged("b")
        now += 4000
        check("exception = FAILED", p.tick() == LP.Result.FAILED)
    }

    // edit during the start is not lost: stays pending with a fresh timer
    run {
        var pRef: LP? = null
        val h = object : LP.Host {
            var starts = 0
            override fun syntaxError(text: String): String? { pRef!!.onTextChanged("newer"); return null }
            override fun canAutoLaunch() = true
            override fun start(text: String): Boolean { starts++; return true }
        }
        val p = LP(h) { now }; pRef = p
        p.enabled = true; p.intervalSec = 3
        now = 1000
        p.onTextChanged("a"); p.onTextChanged("b")
        now += 4000
        check("start of old text", p.tick() == LP.Result.STARTED && h.starts == 1)
        check("newer text pending", p.isPending())
        now += 4000
        check("newer text runs next", p.tick() == LP.Result.STARTED && h.starts == 2)
    }

    // stale results are dropped: edit during syntax check / start / offer must not leave error, offer or failure for old text
    run {
        var pRef: LP? = null
        val h = object : LP.Host {
            var auto = true
            var fail = false
            var syn: String? = null
            override fun syntaxError(text: String): String? { pRef!!.onTextChanged("newer"); return syn }
            override fun canAutoLaunch() = auto
            override fun start(text: String): Boolean = !fail
        }
        val p = LP(h) { now }; pRef = p
        p.enabled = true; p.intervalSec = 3
        now = 1000; p.onTextChanged("a"); p.onTextChanged("b"); now += 4000
        h.syn = "1|x"
        check("stale syntax error", p.tick() == LP.Result.SYNTAX_ERROR && p.error == null && p.isPending())
        h.syn = null; h.auto = false; p.onTextChanged("c"); now += 4000
        check("stale offer dropped", p.tick() == LP.Result.WAITING && !p.offer)
        h.auto = true; h.fail = true; p.onTextChanged("d"); now += 4000
        check("stale failure dropped", p.tick() == LP.Result.FAILED && p.failure == null && p.isPending())
    }

    // stale ok start keeps its own hash as lastRunHash and does not clear flags of the newer text
    run {
        var pRef: LP? = null
        val h = object : LP.Host {
            var starts = 0
            override fun syntaxError(text: String): String? = null
            override fun canAutoLaunch() = true
            override fun start(text: String): Boolean { starts++; pRef!!.onTextChanged("a"); return true }
        }
        val p = LP(h) { now }; pRef = p
        p.enabled = true; p.intervalSec = 3
        now = 1000; p.onTextChanged("a"); p.onTextChanged("b"); now += 4000
        check("run b, editor back to a", p.tick() == LP.Result.STARTED && h.starts == 1)
        now += 4000
        check("a differs from last run (b): runs", p.tick() == LP.Result.STARTED && h.starts == 2)
    }

    // runNow does not run in parallel with tick (and the other way round)
    run {
        var pRef: LP? = null
        var inner: LP.Result? = null
        val h = object : LP.Host {
            var starts = 0
            override fun syntaxError(text: String): String? { inner = pRef!!.runNow("zzz"); return null }
            override fun canAutoLaunch() = true
            override fun start(text: String): Boolean { starts++; return true }
        }
        val p = LP(h) { now }; pRef = p
        p.enabled = true; p.intervalSec = 3
        now = 1000; p.onTextChanged("a"); p.onTextChanged("b"); now += 4000
        check("tick runs, nested runNow is refused", p.tick() == LP.Result.STARTED && inner == LP.Result.WAITING && h.starts == 1)
        val h2 = FakeHost(); val p2 = lp(h2)
        // acquired/released wrap the run (and only a run that got the slot), released even on a syntax error
        val h3 = FakeHost(); val p3 = lp(h3); val log = ArrayList<String>()
        p3.runNow("x", { log.add("a") }, { log.add("r") })
        p3.runNow("(", { log.add("a") }, { log.add("r") })
        check("runNow acquired/released around each run", log == listOf("a", "r", "a", "r"))
        check("runNow after tick works", p2.runNow("x") == LP.Result.STARTED && p2.runNow("y") == LP.Result.STARTED && h2.starts == 2)
    }

    // preview modes: ids, fallback, auto-launch rules
    check("mode ids", LP.Mode.PIP.id == 0 && LP.Mode.SPLIT.id == 1 && LP.Mode.MANUAL.id == 2)
    check("mode fromId", LP.Mode.fromId(0) == LP.Mode.PIP && LP.Mode.fromId(1) == LP.Mode.SPLIT && LP.Mode.fromId(2) == LP.Mode.MANUAL)
    check("mode fromId unknown = PIP (default)", LP.Mode.fromId(-1) == LP.Mode.PIP && LP.Mode.fromId(99) == LP.Mode.PIP)
    for (split in listOf(false, true)) {
        check("PIP supported: auto launch always (split=$split)", LP.autoLaunchAllowed(LP.Mode.PIP, split, true))
        check("MANUAL never auto (split=$split)", !LP.autoLaunchAllowed(LP.Mode.MANUAL, split, true) && !LP.autoLaunchAllowed(LP.Mode.MANUAL, split, false))
    }
    check("PIP unsupported: old rule, no split", !LP.autoLaunchAllowed(LP.Mode.PIP, false, false))
    check("PIP unsupported: old rule, split", LP.autoLaunchAllowed(LP.Mode.PIP, true, false))
    check("SPLIT only in split screen", LP.autoLaunchAllowed(LP.Mode.SPLIT, true, true) && !LP.autoLaunchAllowed(LP.Mode.SPLIT, false, true))
    check("usesPip", LP.usesPip(LP.Mode.PIP, true) && !LP.usesPip(LP.Mode.PIP, false) && !LP.usesPip(LP.Mode.SPLIT, true) && !LP.usesPip(LP.Mode.MANUAL, true))
    run {
        // host that follows the mode: PIP (supported) starts by timer, MANUAL only offers the banner
        var mode = LP.Mode.PIP
        val h = FakeHost()
        val host = object : LP.Host {
            override fun syntaxError(text: String) = h.syntaxError(text)
            override fun canAutoLaunch() = LP.autoLaunchAllowed(mode, false, true)
            override fun start(text: String) = h.start(text)
        }
        now = 1000
        val p = LP(host) { now }; p.enabled = true; p.intervalSec = 3
        p.onTextChanged("a"); p.onTextChanged("b"); now += 4000
        check("PIP mode: timer starts the window", p.tick() == LP.Result.STARTED && h.starts == 1)
        mode = LP.Mode.MANUAL
        p.onTextChanged("c"); now += 4000
        check("MANUAL mode: banner, no start", p.tick() == LP.Result.OFFER && p.offer && h.starts == 1)
        check("MANUAL mode: banner tap starts", p.runNow("c") == LP.Result.STARTED && h.starts == 2 && !p.offer)
    }

    println("LivePreviewTest: $total checks, $fails failed")
    if (fails > 0) System.exit(1)
}
