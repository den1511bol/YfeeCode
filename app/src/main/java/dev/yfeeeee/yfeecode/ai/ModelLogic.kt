// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import java.util.Locale

/** Pure logic of the model loader (no Android imports, so it can be compiled and checked on its own). */
object ModelLogic {
    /** Phones with less RAM than this (MB, as reported by ActivityManager) get the small 0.5B model. */
    const val SMALL_MODEL_RAM_MB = 3500L

    /** Free space needed before a download: file size plus 10% reserve. */
    const val SPACE_FACTOR = 1.1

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

    fun neededBytes(modelSize: Long): Long = (modelSize * SPACE_FACTOR).toLong()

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
        failCount: Int = 0, arm64: Boolean = true
    ): Boolean = enabled && autoDownload && !userOptOut && !busy && !ready && arm64 && failCount < MAX_AUTO_FAILS

    /** Failure counter after one more failed download. */
    fun nextFailCount(c: Int): Int = if (c < 0) 1 else if (c >= 1000) c else c + 1

    /** A row in this state is still alive (running, queued, paused): a new enqueue of the same model must keep it. */
    fun isActiveKind(k: Kind): Boolean = k == Kind.QUEUED || k == Kind.WAITING_WIFI || k == Kind.DOWNLOADING

    /** Manual start is ignored while a download is already running. */
    fun canStartManually(busy: Boolean): Boolean = !busy

    /** Has the network type of the running download diverged from the current Wi-Fi-only setting? */
    fun wifiChangeNeedsRestart(active: Boolean, startedWifiOnly: Boolean, wifiOnly: Boolean): Boolean =
        active && startedWifiOnly != wifiOnly

    /** Text for the progress line, e.g. "Загрузка 42% (460 МБ из 1,04 ГБ)". */
    fun progressText(percent: Int, bytes: Long, total: Long): String =
        "Загрузка $percent% (${formatSize(bytes)} из ${formatSize(total)})"
}
