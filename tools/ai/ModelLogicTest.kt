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
    check("wifi change: stuck wifi-only, mobile now allowed", L.wifiChangeNeedsRestart(true, true, false, true))
    check("wifi change: running over wifi is not restarted", !L.wifiChangeNeedsRestart(true, true, false, false))
    check("wifi change: started with mobile, wifi-only turned on: keep", !L.wifiChangeNeedsRestart(true, false, true, true))
    check("wifi same", !L.wifiChangeNeedsRestart(true, true, true))
    check("wifi inactive", !L.wifiChangeNeedsRestart(false, true, false))
    // active download rows are kept
    check("active queued", L.isActiveKind(L.classify(L.ST_PENDING, 0, 0, 100, true, 100).kind))
    check("active paused wifi", L.isActiveKind(L.classify(L.ST_PAUSED, 3, 0, 100, true, 100).kind))
    check("active running", L.isActiveKind(L.classify(L.ST_RUNNING, 0, 5, 100, true, 100).kind))
    check("done not active", !L.isActiveKind(L.Kind.DONE) && !L.isActiveKind(L.Kind.FAILED))
    // misc
    check("size fmt", L.formatSize(1117320768L) == "1,04 ГБ" && L.formatSize(491400064L) == "469 МБ")
    check("needed small: +512 MB reserve", L.neededBytes(1000) == 1000L + 512L * 1048576L)
    check("needed big: 10%", L.neededBytes(8988110272L) == (8988110272L * 1.1).toLong())
    check("small model", L.needsSmallModel(3000) && !L.needsSmallModel(4000) && !L.needsSmallModel(0))
    // ---- big models (7B, 14B), auto-pick, dialogs ----
    val MB = 1048576L
    val GB = 1073741824L
    val picks = mapOf(
        "0_5b" to L.Pick("m05", 491400064L), "1_5b" to L.Pick("m15", 1117320768L),
        "3b" to L.Pick("m3", 2497281120L), "7b" to L.Pick("m7", 4683073536L)
    )
    check("pick 16 GB phone, lots of space -> 7B", L.pickId(15000, 50 * GB, picks) == "m7")
    check("pick 12 GB phone (11200) -> 7B", L.pickId(11200, 50 * GB, picks) == "m7")
    check("pick 8 GB phone (7500) -> 7B", L.pickId(7500, 50 * GB, picks) == "m7")
    check("pick 8 GB phone, 4 GB free -> 3B", L.pickId(7500, 4 * GB, picks) == "m3")
    check("pick 8 GB phone, 7B on disk, no space -> 7B", L.pickId(7500, 1 * GB, picks, setOf("m7")) == "m7")
    check("pick 12 GB phone, 2 GB free -> 1.5B", L.pickId(11200, 2 * GB, picks) == "m15")
    check("pick 6 GB phone -> 3B", L.pickId(5600, 50 * GB, picks) == "m3")
    check("pick 5 GB phone (4700) -> 3B", L.pickId(4700, 50 * GB, picks) == "m3")
    check("pick 4 GB phone -> 1.5B", L.pickId(3800, 50 * GB, picks) == "m15")
    check("pick 3 GB phone (2900) -> 1.5B", L.pickId(2900, 50 * GB, picks) == "m15")
    check("pick 2 GB phone -> 0.5B", L.pickId(1900, 50 * GB, picks) == "m05")
    check("pick unknown RAM -> 1.5B", L.pickId(0, 50 * GB, picks) == "m15")
    check("pick nothing fits -> smallest", L.pickId(7500, 100 * MB, picks) == "m05")
    // RAM estimate: file * 1.15 + KV
    val need7 = L.ramNeededMb(4683073536L, 57344L, 6144)
    check("7B RAM need ~5.4 GB ($need7)", need7 in 5300..5600)
    val need3 = L.ramNeededMb(2497281120L, 147456L, 4096)
    check("4B RAM need ~3.3 GB ($need3)", need3 in 3200..3450)
    val need14 = L.ramNeededMb(8988110272L, 196608L, 4096)
    check("14B RAM need ~10.4 GB ($need14)", need14 in 10300..10900)
    check("7B fits an 8 GB phone (7500)", L.fitsRam(7500, need7))
    check("7B does not fit a 6 GB phone", !L.fitsRam(5600, need7))
    check("14B does not fit 12 GB (11200)", !L.fitsRam(11200, need14))
    check("14B fits 16 GB (15000)", L.fitsRam(15000, need14))
    check("unknown RAM fits", L.fitsRam(0, need14) && L.canLoad(0, need14))
    check("14B load refused on 8 GB", !L.canLoad(7500, need14))
    check("7B load allowed on 8 GB", L.canLoad(7500, L.ramNeededMb(4683073536L, 57344L, 4096)))
    // context window
    check("ctx 0.5B -> 2048", L.ctxFor(0.5, 8000) == 2048)
    check("ctx weak phone -> 2048", L.ctxFor(1.5, 3000) == 2048)
    check("ctx 1.5B -> 4096", L.ctxFor(1.5, 6000) == 4096)
    check("ctx 4B -> 4096", L.ctxFor(4.0, 6000) == 4096 && L.ctxFor(4.0, 15000) == 4096)
    check("ctx 7B on 8 GB -> 4096", L.ctxFor(7.0, 7500) == 4096)
    check("ctx 7B on 12 GB -> 6144", L.ctxFor(7.0, 11200) == 6144)
    check("ctx 14B -> 4096", L.ctxFor(14.0, 15000) == 4096)
    check("ctx unknown RAM keeps 4096", L.ctxFor(1.5, 0) == 4096)
    // threads
    check("threads 1+3+4 -> 4 big", L.pickThreads(listOf(3000000L, 2800000L, 2800000L, 2800000L, 2000000L, 2000000L, 2000000L, 2000000L), 8) == 4)
    check("threads 2+6 -> 2", L.pickThreads(listOf(3200000L, 3200000L, 2000000L, 2000000L, 2000000L, 2000000L, 2000000L, 2000000L), 8) == 2)
    check("threads 8 equal -> 6 max", L.pickThreads(List(8) { 2400000L }, 8) == 6)
    check("threads unknown 8 cores -> 4", L.pickThreads(emptyList(), 8) == 4)
    check("threads unknown 4 cores -> 2", L.pickThreads(emptyList(), 4) == 2)
    // upgrade offer: once, only if the pick is bigger than the active model and is not on disk
    check("offer 1.5B -> 7B", L.shouldOfferUpgrade(1.5, 7.0, false, false))
    check("offer shown once", !L.shouldOfferUpgrade(1.5, 7.0, false, true))
    check("no offer when already on disk", !L.shouldOfferUpgrade(1.5, 7.0, true, false))
    check("no offer when active is bigger", !L.shouldOfferUpgrade(7.0, 4.0, false, false))
    check("no offer when equal", !L.shouldOfferUpgrade(1.5, 1.5, false, false))
    // download dialogs
    val big = 4683073536L
    check("confirm: big over mobile, wifi-only off", L.confirmKind(big, false, false, 50 * GB) == L.Confirm.MOBILE_BIG)
    check("confirm: big on wifi", L.confirmKind(big, false, true, 50 * GB) == L.Confirm.BIG)
    check("confirm: wifi-only on, no wifi -> ask about mobile", L.confirmKind(big, true, false, 50 * GB) == L.Confirm.NO_WIFI)
    check("confirm: wifi-only on, no wifi, small file still asks", L.confirmKind(491400064L, true, false, 50 * GB) == L.Confirm.NO_WIFI)
    check("confirm: small file starts at once", L.confirmKind(491400064L, false, false, 50 * GB) == L.Confirm.NONE)
    check("confirm: no space wins", L.confirmKind(big, false, true, 3 * GB) == L.Confirm.NO_SPACE)
    check("confirm: unknown space does not block", L.confirmKind(big, false, true, -1) == L.Confirm.BIG)
    check("confirm: space exactly at the need is enough", L.confirmKind(big, false, true, L.neededBytes(big)) == L.Confirm.BIG)
    check("title 4,36 ГБ", L.confirmTitle(big) == "Скачать 4,36 ГБ?")
    check("mobile text", L.confirmText(L.Confirm.MOBILE_BIG, big, 0).contains("по мобильной сети") && L.confirmText(L.Confirm.MOBILE_BIG, big, 0).contains("трафик"))
    check("no wifi text", L.confirmText(L.Confirm.NO_WIFI, big, 0).startsWith("Wi-Fi нет. Скачать по мобильной сети?"))
    check("no space text has free", L.confirmText(L.Confirm.NO_SPACE, big, 2 * GB).contains("свободно 2,00 ГБ"))
    check("request: wifi-only on, not confirmed -> wifi", L.requestWifiOnly(true, false))
    check("request: confirmed mobile -> any network", !L.requestWifiOnly(true, true))
    check("request: wifi-only off -> any network", !L.requestWifiOnly(false, false))
    // silent auto-download
    check("auto: 1.5B on wifi", L.shouldAutoDownload(true, true, false, false, false, 0, true, 1117320768L, true))
    check("auto: 1.5B on mobile blocked", !L.shouldAutoDownload(true, true, false, false, false, 0, true, 1117320768L, false))
    check("auto: 0.5B on mobile allowed", L.shouldAutoDownload(true, true, false, false, false, 0, true, 491400064L, false))
    check("auto: 7B never silent", !L.shouldAutoDownload(true, true, false, false, false, 0, true, big, true))
    check("auto: 2 GB edge on wifi", L.autoSizeAllowed(2L * GB, true) && !L.autoSizeAllowed(2L * GB + 1, true))
    // load errors
    check("load fail text with smaller", L.loadFailMessage("Qwen2.5-Coder 7B", "Qwen3 4B", true).contains("не хватает памяти") && L.loadFailMessage("Qwen2.5-Coder 7B", "Qwen3 4B", true).contains("Qwen3 4B"))
    check("load fail text smallest", !L.loadFailMessage("0.5B", null, false).contains("поменьше"))
    check("load hint", L.LOAD_HINT == "Загрузка модели может занять до минуты")
    // active model of an old install (empty id) is pinned, a later bigger download must not take over
    check("pin: empty id and a ready model", L.shouldPinActive("", true))
    check("pin: nothing on disk, nothing to pin", !L.shouldPinActive("", false))
    check("pin: id already set", !L.shouldPinActive("qwen25coder-1_5b", true))
    check("biggestReady picks the biggest", L.biggestReady(mapOf("a" to 1117320768L, "b" to 2497281120L)) == "b")
    check("biggestReady of none is null", L.biggestReady(emptyMap()) == null)
    val pinned = if (L.shouldPinActive("", true)) L.biggestReady(mapOf("small" to 1117320768L)) else null
    check("pin keeps the old model after a bigger one appears", pinned == "small" && L.shouldPinActive("small", true).not())
    // RAM thresholds of the auto-pick ladder
    val ladder = mapOf("7b" to L.Pick("m7", 4683073536L), "3b" to L.Pick("m4", 2497281120L), "1_5b" to L.Pick("m15", 1117320768L), "0_5b" to L.Pick("m05", 491400064L))
    check("pick: 7200 MB -> 7B", L.pickId(7200, -1, ladder) == "m7")
    check("pick: 7199 MB -> 3B", L.pickId(7199, -1, ladder) == "m4")
    check("pick: 4600 MB -> 3B", L.pickId(4600, -1, ladder) == "m4")
    check("pick: 4599 MB -> 1.5B", L.pickId(4599, -1, ladder) == "m15")
    check("pick: 2799 MB -> 0.5B", L.pickId(2799, -1, ladder) == "m05")
    println("checks: $total, failed: $fails")
    if (fails > 0) System.exit(1)
}
