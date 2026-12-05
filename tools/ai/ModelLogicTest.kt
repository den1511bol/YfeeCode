// YfeeCode — developer: @yfeeeee
// Pure-logic check of ModelLogic (compiled standalone with kotlin-compiler-embeddable).
import dev.yfeeeee.yfeecode.ai.ModelLogic as L
var fails = 0
var total = 0
fun check(n: String, c: Boolean) { total++; if (!c) { fails++; println("FAIL: $n") } }
fun main() {
    // auto-download
    check("auto basic", L.shouldAutoDownload(true, true, false, false, false))
    check("auto disabled", !L.shouldAutoDownload(false, true, false, false, false))
    check("auto off", !L.shouldAutoDownload(true, false, false, false, false))
    check("auto optout", !L.shouldAutoDownload(true, true, true, false, false))
    check("auto busy", !L.shouldAutoDownload(true, true, false, true, false))
    check("auto ready", !L.shouldAutoDownload(true, true, false, false, true))
    check("failure blocks auto", !L.shouldAutoDownload(true, true, false, false, false, failCount = 1))
    check("2 failures block auto", !L.shouldAutoDownload(true, true, false, false, false, failCount = 2))
    check("no arm64 blocks auto", !L.shouldAutoDownload(true, true, false, false, false, 0, false))
    // fail counter: failure then manual reset
    var c = 0
    check("fresh allows", L.shouldAutoDownload(true, true, false, false, false, c))
    c = L.nextFailCount(c)
    check("count 1", c == 1)
    check("after failure blocked", !L.shouldAutoDownload(true, true, false, false, false, c))
    c = 0 // startDownload resets
    check("manual start unblocks", L.shouldAutoDownload(true, true, false, false, false, c))
    check("nextFailCount neg", L.nextFailCount(-5) == 1)
    check("nextFailCount cap", L.nextFailCount(1000) == 1000)
    // manual start
    check("manual ok idle", L.canStartManually(false))
    check("manual ignored busy", !L.canStartManually(true))
    // sha
    check("sha equal", L.sha256Matches("AbC1", "abc1"))
    check("sha differ", !L.sha256Matches("abc1", "abc2"))
    check("sha empty expected is error", !L.sha256Matches("", ""))
    check("sha empty expected vs value", !L.sha256Matches("", "abc"))
    // classify
    val v1 = L.classify(L.ST_PAUSED, 2, 10, 100, false, 100)
    check("paused net, not wifiOnly", v1.kind == L.Kind.QUEUED && v1.message == L.NET_LIMITED)
    val v2 = L.classify(L.ST_PAUSED, 2, 10, 100, true, 100)
    check("paused net, wifiOnly", v2.kind == L.Kind.WAITING_WIFI && v2.message.isEmpty())
    check("paused queued-for-wifi", L.classify(L.ST_PAUSED, 3, 0, 100, false, 100).kind == L.Kind.WAITING_WIFI)
    check("paused retry", L.classify(L.ST_PAUSED, 1, 0, 100, true, 100).kind == L.Kind.QUEUED)
    check("running", L.classify(L.ST_RUNNING, 0, 50, 100, true, 100).percent == 50)
    check("done", L.classify(L.ST_SUCCESSFUL, 0, 100, 100, true, 100).kind == L.Kind.DONE)
    check("failed 404", L.classify(L.ST_FAILED, 404, 0, 0, true, 100).message == "Сервер вернул ошибку 404")
    check("failed space", L.classify(L.ST_FAILED, 1006, 0, 0, true, 1000).message.startsWith("Не хватает места"))
    // wifi change
    check("wifi change active", L.wifiChangeNeedsRestart(true, true, false))
    check("wifi same", !L.wifiChangeNeedsRestart(true, true, true))
    check("wifi inactive", !L.wifiChangeNeedsRestart(false, true, false))
    // active download rows are kept
    check("active queued", L.isActiveKind(L.classify(L.ST_PENDING, 0, 0, 100, true, 100).kind))
    check("active paused wifi", L.isActiveKind(L.classify(L.ST_PAUSED, 3, 0, 100, true, 100).kind))
    check("active running", L.isActiveKind(L.classify(L.ST_RUNNING, 0, 5, 100, true, 100).kind))
    check("done not active", !L.isActiveKind(L.Kind.DONE) && !L.isActiveKind(L.Kind.FAILED))
    // misc
    check("size fmt", L.formatSize(1117320768L) == "1,04 ГБ" && L.formatSize(491400064L) == "469 МБ")
    check("needed", L.neededBytes(1000) == 1100L)
    check("small model", L.needsSmallModel(3000) && !L.needsSmallModel(4000) && !L.needsSmallModel(0))
    println("checks: $total, failed: $fails")
    if (fails > 0) System.exit(1)
}
