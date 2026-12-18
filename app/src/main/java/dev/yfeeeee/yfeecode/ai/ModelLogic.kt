// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import java.util.Locale

/** Pure logic of the model loader (no Android imports, so it can be compiled and checked on its own). */
object ModelLogic {
    /** Phones with less RAM than this (MB, as reported by ActivityManager) get the small 0.5B model. */
    const val SMALL_MODEL_RAM_MB = 3500L

    /** Free space needed before a download: file size plus 10% reserve, but not less than [SPACE_MIN_RESERVE] extra. */
    const val SPACE_FACTOR = 1.1
    const val SPACE_MIN_RESERVE = 512L * 1048576L

    /** Models above this size are never fetched silently: a confirmation dialog with the size comes first. */
    const val BIG_BYTES = 500L * 1048576L

    /** Auto-download (no user tap) is limited to models up to this size; bigger ones need the "Download" button. */
    const val AUTO_MAX_BYTES = 2L * 1073741824L

    /** RAM the OS and other apps keep for themselves: a model fits only if total RAM covers [ramNeededMb] plus this. */
    const val OS_HEADROOM_MB = 1200L

    /** Hard floor for loading: below it the process would be killed by the low-memory killer, so the load is refused. */
    const val LOAD_HEADROOM_MB = 500L

    /** Context window sizes: tiny phone / 0.5B, normal, and 7B on phones with a lot of RAM. */
    const val CTX_SMALL = 2048
    const val CTX_NORMAL = 4096
    const val CTX_LARGE = 6144

    /** Total RAM (MB, as ActivityManager reports it) from which the 7B model gets the larger window. */
    const val LARGE_CTX_RAM_MB = 10000L

    // Values of android.app.DownloadManager.STATUS_* (copied so this file stays free of Android).
    const val ST_PENDING = 1
    const val ST_RUNNING = 2
    const val ST_PAUSED = 4
    const val ST_SUCCESSFUL = 8
    const val ST_FAILED = 16

    enum class Kind { QUEUED, WAITING_WIFI, DOWNLOADING, DONE, FAILED }

    /** Download view without Android types: the manager maps it to its State. */
    data class View(val kind: Kind, val percent: Int = 0, val bytes: Long = 0, val total: Long = 0, val message: String = "")

    fun needsSmallModel(totalMemMb: Long): Boolean = totalMemMb in 1 until SMALL_MODEL_RAM_MB

    fun neededBytes(modelSize: Long): Long = maxOf((modelSize * SPACE_FACTOR).toLong(), modelSize + SPACE_MIN_RESERVE)

    /** Estimated RAM in MB: file * 1.15 (mapped weights and buffers) + KV cache of [nCtx] tokens. */
    fun ramNeededMb(fileBytes: Long, kvBytesPerToken: Long, nCtx: Int): Long =
        (fileBytes * 1.15 / 1048576.0 + kvBytesPerToken.toDouble() * nCtx / 1048576.0).toLong()

    /** The model is comfortable on this phone: total RAM covers the need plus the OS headroom (unknown RAM = 0 = assume yes). */
    fun fitsRam(totalMb: Long, needMb: Long): Boolean = totalMb <= 0 || totalMb >= needMb + OS_HEADROOM_MB

    /** Loading is allowed at all (a model that can never fit must not be mapped: the OS would kill the app). */
    fun canLoad(totalMb: Long, needMb: Long): Boolean = totalMb <= 0 || totalMb >= needMb + LOAD_HEADROOM_MB

    /**
     * Context window for a model of [paramsB] billion parameters on a phone with [totalMb] RAM:
     * 2048 for tiny models or weak phones, 6144 for 7B on 10+ GB, otherwise 4096.
     */
    fun ctxFor(paramsB: Double, totalMb: Long): Int = when {
        paramsB < 1.0 || totalMb in 1 until SMALL_MODEL_RAM_MB -> CTX_SMALL
        paramsB >= 4.0 && paramsB < 10.0 && totalMb >= LARGE_CTX_RAM_MB -> CTX_LARGE
        else -> CTX_NORMAL
    }

    /** Threads: count of "big" cores (max frequency within 75% of the fastest), 2..6; without frequency data: cores - 2 within 2..4. */
    fun pickThreads(maxFreqsKhz: List<Long>, cores: Int): Int {
        val f = maxFreqsKhz.filter { it > 0 }
        if (f.isEmpty()) return (cores - 2).coerceIn(2, 4)
        val top = f.max()
        return f.count { it * 4 >= top * 3 }.coerceIn(2, 6)
    }

    /** Old installs have no saved active model while a model is on disk: pin it, or a later bigger download would take over silently. */
    fun shouldPinActive(modelId: String, anyReady: Boolean): Boolean = modelId.isEmpty() && anyReady

    /** Fallback active model when the saved id is unknown: the biggest one on disk (id -> size), null = none on disk. */
    fun biggestReady(readySizes: Map<String, Long>): String? = readySizes.maxByOrNull { it.value }?.key

    /** One catalog row for the auto-pick: id and file size (the 14B never takes part: it is chosen by hand only). */
    data class Pick(val id: String, val sizeBytes: Long)

    /**
     * Auto-pick by phone. Ladder (RAM in MB, thresholds sit below the nominal GB because the system reports less):
     * >=7200 (8 GB and more, 12 GB included) -> 7B if there is room on disk else 3B, >=4600 (5 GB) -> 3B,
     * >=2800 (3 GB) -> 1.5B, else 0.5B. [ladder] = ids from the biggest to the smallest as "7b", "3b", "1_5b", "0_5b" keys.
     * A tier whose file is not on disk and does not fit into [freeBytes] is skipped for the next one down.
     * [onDisk]: ids already downloaded (they need no space).
     */
    fun pickId(totalMb: Long, freeBytes: Long, picks: Map<String, Pick>, onDisk: Set<String> = emptySet()): String {
        val tiers = listOf("9b", "4b", "7b", "3b", "1_5b", "0_5b")
        val start = when {
            totalMb <= 0 -> 3 // unknown RAM: safe middle
            totalMb >= 10000 -> 0 // 12 GB class (POCO X8 Pro): Qwen3.5 9B
            totalMb >= 7200 -> 1 // 8 GB: Qwen3.5 4B Q6
            totalMb >= 4600 -> 3
            totalMb >= 2800 -> 4
            else -> 5
        }
        var i = start
        while (i < tiers.size - 1) {
            val p = picks[tiers[i]]
            if (p != null) {
                val room = p.id in onDisk || freeBytes < 0 || freeBytes >= neededBytes(p.sizeBytes)
                if (room) break
            }
            i++
        }
        return picks[tiers[i]]?.id ?: picks[tiers.last()]?.id ?: ""
    }

    /** Offer a bigger model once: the active model is smaller than the one picked for the phone, and the offer was not shown. */
    fun shouldOfferUpgrade(activeParamsB: Double, recommendedParamsB: Double, recommendedOnDisk: Boolean, shown: Boolean): Boolean =
        !shown && !recommendedOnDisk && activeParamsB > 0 && recommendedParamsB > activeParamsB

    /** What the user must be asked before a download starts. */
    enum class Confirm { NONE, BIG, MOBILE_BIG, NO_WIFI, NO_SPACE }

    /**
     * Dialog before the download. [onWifi]: Wi-Fi (or Ethernet) is the active network now. [free]: free bytes (-1 = unknown).
     * NO_SPACE wins; NO_WIFI = "Wi-Fi-only is on, but there is no Wi-Fi: download over mobile data?" (asked always);
     * MOBILE_BIG = big file over mobile data; BIG = big file on Wi-Fi; small files start at once.
     */
    fun confirmKind(sizeBytes: Long, wifiOnly: Boolean, onWifi: Boolean, free: Long): Confirm = when {
        free in 0 until neededBytes(sizeBytes) -> Confirm.NO_SPACE
        wifiOnly && !onWifi -> Confirm.NO_WIFI
        sizeBytes > BIG_BYTES && !onWifi -> Confirm.MOBILE_BIG
        sizeBytes > BIG_BYTES -> Confirm.BIG
        else -> Confirm.NONE
    }

    /** Over mobile data the request must allow it: when the user confirmed NO_WIFI / MOBILE_BIG, or Wi-Fi-only is off. */
    fun requestWifiOnly(wifiOnlySetting: Boolean, confirmedMobile: Boolean): Boolean = wifiOnlySetting && !confirmedMobile

    fun confirmTitle(sizeBytes: Long): String = "Скачать " + formatSize(sizeBytes) + "?"

    fun confirmText(k: Confirm, sizeBytes: Long, free: Long): String = when (k) {
        Confirm.NO_SPACE -> noSpaceMessage(sizeBytes) + (if (free >= 0) ", свободно " + formatSize(free) else "") + ". Освободите место и повторите."
        Confirm.NO_WIFI -> "Wi-Fi нет. Скачать по мобильной сети? Это может потратить трафик (" + formatSize(sizeBytes) + ")."
        Confirm.MOBILE_BIG -> "Скачать " + formatSize(sizeBytes) + " по мобильной сети? Это может потратить трафик."
        Confirm.BIG -> "Файл большой (" + formatSize(sizeBytes) + "). Загрузка продолжится в фоне и докачается после обрыва сети."
        Confirm.NONE -> ""
    }

    const val LOAD_HINT = "Загрузка модели может занять до минуты"

    fun loadFailMessage(title: String, smallerTitle: String?, outOfMemory: Boolean): String =
        "Не удалось загрузить модель " + title + (if (outOfMemory) ": не хватает памяти." else ".") +
            (if (smallerTitle != null) " Выберите модель поменьше: " + smallerTitle + " (Настройки, ИИ-помощник)." else "")

    /** "1,04 ГБ" (binary units, comma as decimal separator), below 1 GB: "468 МБ". */
    fun formatSize(bytes: Long): String {
        val b = if (bytes < 0) 0 else bytes
        val gb = b / 1073741824.0
        if (gb >= 1.0) return String.format(Locale.ROOT, "%.2f", gb).replace('.', ',') + " ГБ"
        val mb = b / 1048576.0
        if (mb >= 1.0) return String.format(Locale.ROOT, "%.0f", mb) + " МБ"
        return (b / 1024).toString() + " КБ"
    }

    fun percent(bytes: Long, total: Long): Int {
        if (total <= 0 || bytes <= 0) return 0
        val p = (bytes * 100 / total).toInt()
        return if (p < 0) 0 else if (p > 100) 100 else p
    }

    fun noSpaceMessage(modelSize: Long): String = "Не хватает места: нужно " + formatSize(neededBytes(modelSize))

    const val CORRUPTED = "Файл повреждён, повторите загрузку"
    const val NET_LIMITED = "Пауза: сеть ограничена, ждём разрешённую сеть"

    /** After this many failed downloads of a model, auto-download stops until the user taps "Download". */
    const val MAX_AUTO_FAILS = 1

    /** The file is correct only if the catalog has a sha256 and it equals the computed one (empty catalog hash = error). */
    fun sha256Matches(expected: String, actual: String): Boolean =
        expected.isNotEmpty() && expected.equals(actual, ignoreCase = true)

    /** Understandable text for the DownloadManager error code (COLUMN_REASON of a failed row). */
    fun failMessage(reason: Int, modelSize: Long): String = when (reason) {
        1006 -> noSpaceMessage(modelSize)
        1001, 1007, 1009 -> "Ошибка записи файла на устройство"
        1002 -> "Сервер вернул неожиданный ответ"
        1004 -> "Ошибка передачи данных, проверьте сеть"
        1005 -> "Слишком много перенаправлений на сервере"
        1008 -> "Не удалось докачать файл, повторите загрузку"
        in 400..599 -> "Сервер вернул ошибку $reason"
        else -> "Ошибка загрузки, проверьте сеть и повторите"
    }

    /** Maps one DownloadManager row (status, reason, progress) to a View. */
    fun classify(status: Int, reason: Int, bytes: Long, total: Long, wifiOnly: Boolean, modelSize: Long): View {
        val t = if (total > 0) total else modelSize
        return when (status) {
            ST_SUCCESSFUL -> View(Kind.DONE, 100, t, t)
            ST_FAILED -> View(Kind.FAILED, message = failMessage(reason, modelSize))
            ST_PAUSED -> when (reason) {
                3 -> View(Kind.WAITING_WIFI, percent(bytes, t), bytes, t) // PAUSED_QUEUED_FOR_WIFI
                2 -> if (wifiOnly) View(Kind.WAITING_WIFI, percent(bytes, t), bytes, t) // WAITING_FOR_NETWORK
                     else View(Kind.QUEUED, percent(bytes, t), bytes, t, NET_LIMITED)
                else -> View(Kind.QUEUED, percent(bytes, t), bytes, t) // WAITING_TO_RETRY, UNKNOWN
            }
            ST_PENDING -> View(Kind.QUEUED, percent(bytes, t), bytes, t)
            ST_RUNNING -> View(Kind.DOWNLOADING, percent(bytes, t), bytes, t)
            else -> View(Kind.QUEUED, 0, bytes, t)
        }
    }

    /**
     * Auto-download decision: all conditions must hold. [failCount] is the number of failed downloads of this model
     * (bad checksum, DownloadManager error): after the first one only a manual start is allowed. [arm64]: the device
     * can run the native engine at all.
     */
    fun shouldAutoDownload(
        enabled: Boolean, autoDownload: Boolean, userOptOut: Boolean, busy: Boolean, ready: Boolean,
        failCount: Int = 0, arm64: Boolean = true, sizeBytes: Long = 0L, onWifi: Boolean = true
    ): Boolean = enabled && autoDownload && !userOptOut && !busy && !ready && arm64 && failCount < MAX_AUTO_FAILS &&
        autoSizeAllowed(sizeBytes, onWifi)

    /** Silent download: up to 2 GB, and above 500 MB only while Wi-Fi is the active network (no surprise mobile traffic). */
    fun autoSizeAllowed(sizeBytes: Long, onWifi: Boolean): Boolean =
        sizeBytes <= AUTO_MAX_BYTES && (sizeBytes <= BIG_BYTES || onWifi)

    /** Failure counter after one more failed download. */
    fun nextFailCount(c: Int): Int = if (c < 0) 1 else if (c >= 1000) c else c + 1

    /** A row in this state is still alive (running, queued, paused): a new enqueue of the same model must keep it. */
    fun isActiveKind(k: Kind): Boolean = k == Kind.QUEUED || k == Kind.WAITING_WIFI || k == Kind.DOWNLOADING

    /** Manual start is ignored while a download is already running. */
    fun canStartManually(busy: Boolean): Boolean = !busy

    /**
     * A restart (new DownloadManager request, progress is lost) is offered only when it is really needed: the download was started
     * Wi-Fi-only, now mobile data is allowed and it is stuck waiting for Wi-Fi. Anything else keeps running as it is
     * (a request that allows mobile data survives network switches and resumes by itself).
     */
    fun wifiChangeNeedsRestart(active: Boolean, startedWifiOnly: Boolean, wifiOnly: Boolean, waitingWifi: Boolean = true): Boolean =
        active && startedWifiOnly && !wifiOnly && waitingWifi

    /** Text for the progress line, e.g. "Загрузка 42% (460 МБ из 1,04 ГБ)". */
    fun progressText(percent: Int, bytes: Long, total: Long): String =
        "Загрузка $percent% (${formatSize(bytes)} из ${formatSize(total)})"
}
