// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Downloads and keeps AI model files through the system DownloadManager (resume, survives process death).
 * The files live in the app's external files dir: models/<fileName>, no permissions needed. Several models may lie on disk,
 * one is active ([AiPrefs.modelId]); one download runs at a time. [state] describes the model [targetId] (download, check, failure).
 */
object ModelManager {
    sealed class State {
        object NotDownloaded : State()
        object Queued : State()
        object WaitingWifi : State()
        data class Downloading(val percent: Int, val bytes: Long, val total: Long) : State()
        object Verifying : State()
        object Ready : State()
        data class Failed(val message: String) : State()
    }

    var state: State by mutableStateOf<State>(State.NotDownloaded)
        private set

    /** Model the current [state] is about (download in progress, being verified, failed); empty = none yet. */
    var targetId: String by mutableStateOf("")
        private set

    /** Extra text for the Queued state (e.g. "network is restricted"); empty = default label. */
    var queueNote: String by mutableStateOf("")
        private set

    private const val PREFS = "session"
    private const val K_DL_ID = "ai_dl_id"
    private const val K_DL_MODEL = "ai_dl_model"
    private const val K_DL_WIFI = "ai_dl_wifi"
    private const val K_READY = "ai_ready_"
    private const val K_PATH = "ai_path_"
    private const val K_FAIL = "ai_fail_"

    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val verifying = AtomicBoolean(false)
    /** Bumped by delete/cancel: a running checksum thread of an older generation must stay silent. */
    private val gen = AtomicInteger(0)
    private val refreshing = AtomicBoolean(false)
    private val autoChecked = AtomicBoolean(false)
    private var receiverOn = false
    private var prefsLoaded = false

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun dm(ctx: Context) = ctx.applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private fun modelsDir(ctx: Context): File? = ctx.applicationContext.getExternalFilesDir(null)?.let { File(it, "models") }
    private fun fileOf(ctx: Context, m: ModelInfo): File? = modelsDir(ctx)?.let { File(it, m.fileName) }
    private fun dlId(ctx: Context): Long = sp(ctx).getLong(K_DL_ID, -1L)
    private fun failCount(ctx: Context, m: ModelInfo): Int = sp(ctx).getInt(K_FAIL + m.id, 0)
    private fun addFail(ctx: Context, m: ModelInfo) {
        sp(ctx).edit().putInt(K_FAIL + m.id, ModelLogic.nextFailCount(failCount(ctx, m))).apply()
    }
    /** Synchronous mirror of [state] for background threads (the Compose state itself is written on the main thread only). */
    @Volatile private var cur: State = State.NotDownloaded
    @Volatile private var curTarget: String = ""
    private fun publishState(s: State, mid: String? = null) {
        cur = s
        if (mid != null) curTarget = mid
        val t = curTarget
        if (Looper.myLooper() == Looper.getMainLooper()) { state = s; targetId = t } else main.post { state = s; targetId = t }
    }
    private fun setNote(n: String) { if (Looper.myLooper() == Looper.getMainLooper()) queueNote = n else main.post { queueNote = n } }
    private fun bg(name: String, work: () -> Unit) {
        Thread({ try { work() } catch (_: Exception) { } catch (_: OutOfMemoryError) { } }, name).apply { isDaemon = true; start() }
    }

    /** Cheap and idempotent (prefs once, receiver once); the real state is read in a background thread. */
    fun init(ctx: Context) {
        val app = ctx.applicationContext
        synchronized(lock) {
            if (!prefsLoaded) { AiPrefs.load(app); prefsLoaded = true }
            if (!receiverOn) {
                try {
                    ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
                        override fun onReceive(c: Context, i: Intent) { refreshAsync(c) }
                    }, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED)
                    receiverOn = true
                } catch (_: Exception) { }
            }
        }
        refreshAsync(app)
    }

    /** Ready file: marker set, file exists and has the catalog size. The path is the one that was actually verified. */
    private fun readyFile(ctx: Context, m: ModelInfo): File? {
        val path = sp(ctx).getString(K_PATH + m.id, null)
        val f = if (path != null) File(path) else fileOf(ctx, m) ?: return null
        if (!sp(ctx).getBoolean(K_READY + m.id, false)) return null
        if (f.isFile && f.length() == m.sizeBytes) return f
        sp(ctx).edit().remove(K_READY + m.id).remove(K_PATH + m.id).apply() // file vanished or changed: marker is stale
        return null
    }

    /** Ids of the models that are fully downloaded and verified (cheap: prefs and file sizes). */
    fun readyIds(ctx: Context): Set<String> = try {
        ModelCatalog.models.filter { readyFile(ctx, it) != null }.map { it.id }.toSet()
    } catch (_: Exception) { emptySet() }

    fun isInstalled(ctx: Context, m: ModelInfo): Boolean = try { readyFile(ctx, m) != null } catch (_: Exception) { false }

    /** Wi-Fi (or Ethernet) is the active network right now. */
    fun onWifi(ctx: Context): Boolean = try {
        val cm = ctx.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    } catch (_: Exception) { false }

    fun modelFile(ctx: Context): File? = try {
        CustomModels.fileOf(ctx, AiPrefs.modelId) ?: readyFile(ctx, AiPrefs.selected(ctx))
    } catch (_: Exception) { null }

    fun isReady(ctx: Context): Boolean = modelFile(ctx) != null

    /** refresh() off the main thread; calls that arrive while one is running are dropped. */
    fun refreshAsync(ctx: Context) {
        val app = ctx.applicationContext
        if (!refreshing.compareAndSet(false, true)) return
        bg("ai-model-refresh") { try { refresh(app) } finally { refreshing.set(false) } }
    }

    /** Re-reads the real situation (marker, file, DownloadManager row) into [state]. Call off the main thread when possible. */
    fun refresh(ctx: Context) {
        synchronized(lock) {
            try { refreshLocked(ctx.applicationContext) } catch (_: Exception) { publishState(State.NotDownloaded) }
        }
    }

    private fun refreshLocked(app: Context) {
        AiPrefs.pinActive(app) // old install: freeze the model that was in use before a bigger one lands on disk
        val sel = AiPrefs.selected(app)
        if (verifying.get()) { publishState(State.Verifying); return }
        val id = dlId(app)
        if (id >= 0) {
            val m = ModelCatalog.byId(sp(app).getString(K_DL_MODEL, ""))
            if (m == null) { // row of an unknown model: drop it
                dropDownload(app)
                cleanPartial(app)
            } else {
                val v = query(app, id, m)
                if (v == null) { // row is gone: the user cancelled it in the system shade = opt-out, do not restart on every launch
                    sp(app).edit().remove(K_DL_ID).remove(K_DL_MODEL).apply()
                    if (readyFile(app, m) == null) { AiPrefs.userOptOut = true; AiPrefs.save(app) }
                } else {
                    when (v.kind) {
                        ModelLogic.Kind.QUEUED -> { setNote(v.message); publishState(State.Queued, m.id) }
                        ModelLogic.Kind.WAITING_WIFI -> publishState(State.WaitingWifi, m.id)
                        ModelLogic.Kind.DOWNLOADING -> publishState(State.Downloading(v.percent, v.bytes, v.total), m.id)
                        ModelLogic.Kind.FAILED -> {
                            // count the failure, drop the row: nothing restarts by itself, only the "Download" button
                            addFail(app, m)
                            dropDownload(app)
                            cleanPartial(app)
                            publishState(State.Failed(v.message), m.id)
                        }
                        ModelLogic.Kind.DONE -> verifyDone(app, m, id)
                    }
                    return
                }
            }
        }
        // no download row: a finished file may be lying around (download completed in the background)
        for (m in ModelCatalog.models) {
            if (readyFile(app, m) != null) continue
            val f = fileOf(app, m)
            if (f != null && f.isFile && f.length() == m.sizeBytes) { verify(app, m, f); return }
        }
        if (readyFile(app, sel) != null) publishState(State.Ready, sel.id)
        else if (cur !is State.Failed) publishState(State.NotDownloaded, sel.id) // keep a shown failure until the next start
    }

    private fun query(ctx: Context, id: Long, m: ModelInfo): ModelLogic.View? {
        val c = dm(ctx).query(DownloadManager.Query().setFilterById(id)) ?: return null
        c.use {
            if (!it.moveToFirst()) return null
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            val bytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return ModelLogic.classify(status, reason, bytes, total, sp(ctx).getBoolean(K_DL_WIFI, true), m.sizeBytes)
        }
    }

    /** File the finished download really landed in (COLUMN_LOCAL_URI), or null. */
    private fun localFile(ctx: Context, id: Long): File? {
        val c = dm(ctx).query(DownloadManager.Query().setFilterById(id)) ?: return null
        c.use {
            if (!it.moveToFirst()) return null
            val uri = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)) ?: return null
            val path = Uri.parse(uri).path ?: return null
            return File(path)
        }
    }

    /** Download is done: normalise the file name (DownloadManager may add "-1") and verify exactly that file. */
    private fun verifyDone(app: Context, m: ModelInfo, id: Long) {
        val expected = fileOf(app, m)
        var f: File? = localFile(app, id)
        if (f == null || !f.isFile) f = expected
        if (f != null && expected != null && f.isFile && f.canonicalPath != expected.canonicalPath) {
            try { if (expected.exists()) expected.delete() } catch (_: Exception) { }
            if (f.renameTo(expected)) f = expected
        }
        if (f == null) { publishState(State.NotDownloaded, m.id); return }
        verify(app, m, f)
    }

    /** Size check right away, sha256 in a background thread (about 1 GB). */
    private fun verify(ctx: Context, m: ModelInfo, f: File) {
        if (!f.isFile) { publishState(State.NotDownloaded, m.id); return }
        if (f.length() != m.sizeBytes) { corrupted(ctx, m, f); return }
        if (!verifying.compareAndSet(false, true)) return
        val myGen = gen.get()
        publishState(State.Verifying, m.id)
        Thread({
            var ok = false
            try { ok = ModelLogic.sha256Matches(m.sha256, sha256(f) { gen.get() != myGen } ?: "") } catch (_: Exception) { } catch (_: OutOfMemoryError) { }
            synchronized(lock) {
                if (gen.get() == myGen) { // not deleted/cancelled meanwhile
                    verifying.set(false)
                    if (ok) {
                        sp(ctx).edit().putBoolean(K_READY + m.id, true).putString(K_PATH + m.id, f.absolutePath).apply()
                        publishState(State.Ready, m.id)
                    } else corrupted(ctx, m, f)
                }
            }
        }, "ai-model-verify").apply { isDaemon = true; start() }
    }

    private fun corrupted(ctx: Context, m: ModelInfo, f: File) {
        try { f.delete() } catch (_: Exception) { }
        dropDownload(ctx)
        cleanPartial(ctx)
        addFail(ctx, m)
        publishState(State.Failed(ModelLogic.CORRUPTED), m.id)
    }

    /** SHA-256 of the file as hex, or null if [cancelled] turned true while reading. */
    private fun sha256(f: File, cancelled: () -> Boolean): String? {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(1 shl 20)
            while (true) {
                if (cancelled()) return null
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Removes the DownloadManager row (this also deletes its file) and forgets the id. */
    private fun dropDownload(ctx: Context) {
        val id = dlId(ctx)
        if (id >= 0) try { dm(ctx).remove(id) } catch (_: Exception) { }
        sp(ctx).edit().remove(K_DL_ID).remove(K_DL_MODEL).apply()
    }

    /** Deletes partial files: every .gguf.tmp and every .gguf that is not a verified (ready) model file. Ready models stay. */
    private fun cleanPartial(ctx: Context) {
        val dir = modelsDir(ctx) ?: return
        val keep = HashSet<String>()
        // a live download row owns its file: never delete it from under DownloadManager
        if (dlId(ctx) >= 0) ModelCatalog.byId(sp(ctx).getString(K_DL_MODEL, ""))?.let { keep.add(it.fileName); keep.add(it.fileName + ".tmp") }
        for (m in ModelCatalog.models) readyFile(ctx, m)?.let { keep.add(it.name) }
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in keep && !f.name.startsWith("custom-") && (f.name.endsWith(".gguf") || f.name.endsWith(".gguf.tmp"))) {
                try { f.delete() } catch (_: Exception) { }
            }
        }
    }

    private fun isBusy(s: State) = s is State.Queued || s is State.WaitingWifi || s is State.Downloading
    private fun isBusyNow() = isBusy(cur)

    /** A download is running or being checked (UI: do not offer anything new meanwhile). */
    fun isDownloading(): Boolean = isBusyNow() || verifying.get()

    /** Re-reads the situation after a change of the active model / files; [cur] is reset so a shown failure does not stick. */
    private fun settle(app: Context) {
        if (cur is State.Failed) cur = State.NotDownloaded
        try { refreshLocked(app) } catch (_: Exception) { publishState(State.NotDownloaded) }
    }

    /** Explicit start (button). Resets the opt-out flag and the failure counter; ignored while a download runs. */
    fun startDownload(ctx: Context, model: ModelInfo, wifiOnly: Boolean): Boolean {
        val app = ctx.applicationContext
        if (!ModelLogic.canStartManually(isBusyNow() || verifying.get())) return false
        AiPrefs.pinActive(app)
        AiPrefs.userOptOut = false
        // the first model becomes active by itself; with a ready active model the new one waits for "Use"
        if (readyFile(app, AiPrefs.selected(app)) == null) AiPrefs.modelId = model.id
        AiPrefs.save(app)
        sp(app).edit().putInt(K_FAIL + model.id, 0).apply()
        setNote("")
        publishState(if (wifiOnly) State.WaitingWifi else State.Queued, model.id) // immediate feedback, repeated taps are ignored
        bg("ai-model-start") { enqueue(app, model, wifiOnly) }
        return true
    }

    /** Restarts a running download with the current network type: drop + enqueue in the background under one lock. */
    fun restartDownload(ctx: Context, model: ModelInfo, wifiOnly: Boolean) {
        val app = ctx.applicationContext
        if (verifying.get()) return
        AiPrefs.pinActive(app)
        AiPrefs.userOptOut = false
        AiPrefs.save(app)
        sp(app).edit().putInt(K_FAIL + model.id, 0).apply()
        setNote("")
        publishState(if (wifiOnly) State.WaitingWifi else State.Queued, model.id)
        bg("ai-model-restart") { enqueue(app, model, wifiOnly, restart = true) }
    }

    private fun enqueue(app: Context, model: ModelInfo, wifiOnly: Boolean, restart: Boolean = false) {
        synchronized(lock) {
            try {
                if (verifying.get()) return
                if (readyFile(app, model) != null) { publishState(State.Ready, model.id); return }
                if (!restart) {
                    // the same model is already downloading / queued / waiting for Wi-Fi: keep it, do not lose progress
                    val id = dlId(app)
                    if (id >= 0 && sp(app).getString(K_DL_MODEL, "") == model.id) {
                        val v = query(app, id, model)
                        if (v != null && ModelLogic.isActiveKind(v.kind)) {
                            refreshLocked(app)
                            return
                        }
                    }
                }
                val dir = modelsDir(app)
                if (dir == null) { publishState(State.Failed("Нет доступа к памяти устройства"), model.id); return }
                dropDownload(app)
                cleanPartial(app) // also removes the old partial file of this model: DownloadManager would rename the new one
                dir.mkdirs()
                val free = try { StatFs(dir.path).availableBytes } catch (_: Exception) { Long.MAX_VALUE }
                if (free < ModelLogic.neededBytes(model.sizeBytes)) {
                    publishState(State.Failed(ModelLogic.noSpaceMessage(model.sizeBytes)), model.id)
                    return
                }
                val req = DownloadManager.Request(Uri.parse(model.url))
                    .setTitle("ИИ-помощник YfeeCode")
                    .setDescription(model.title)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setAllowedNetworkTypes(
                        if (wifiOnly) DownloadManager.Request.NETWORK_WIFI
                        else DownloadManager.Request.NETWORK_WIFI or DownloadManager.Request.NETWORK_MOBILE
                    )
                    .setDestinationInExternalFilesDir(app, null, "models/" + model.fileName)
                if (!wifiOnly) req.setAllowedOverMetered(true).setAllowedOverRoaming(false)
                val id = dm(app).enqueue(req)
                sp(app).edit().putLong(K_DL_ID, id).putString(K_DL_MODEL, model.id).putBoolean(K_DL_WIFI, wifiOnly).apply()
                publishState(if (wifiOnly) State.WaitingWifi else State.Queued, model.id)
                refreshLocked(app)
            } catch (e: Exception) {
                publishState(State.Failed("Не удалось начать загрузку"), model.id)
            }
        }
    }

    /** Stops the download and removes the partial file; auto-download will not restart it. Ready models stay. */
    fun cancel(ctx: Context) {
        val app = ctx.applicationContext
        if (verifying.get()) return
        synchronized(lock) {
            dropDownload(app)
            cleanPartial(app)
            AiPrefs.userOptOut = true
            AiPrefs.save(app)
            settle(app) // Ready when the active model is on disk and no other download is running
        }
    }

    /** Makes a ready model the active one (the caller unloads the engine). Returns false if it is not ready. */
    fun setActive(ctx: Context, m: ModelInfo): Boolean {
        val app = ctx.applicationContext
        if (readyFile(app, m) == null) return false
        synchronized(lock) {
            AiPrefs.modelId = m.id
            AiPrefs.save(app)
            settle(app) // a download of another model keeps its state
        }
        return true
    }

    /**
     * Deletes the file of model [m] and its ready marker. If it was the active one, another ready model (the biggest) takes over;
     * auto-download is blocked only when no model is left. Works during checksum verification too: the check is cancelled.
     */
    fun delete(ctx: Context, m: ModelInfo) {
        val app = ctx.applicationContext
        synchronized(lock) {
            if (verifying.get() && curTarget == m.id) { // only the check of this very model is cancelled
                gen.incrementAndGet() // an older verify thread sees this and stays silent
                verifying.set(false)
            }
            if (sp(app).getString(K_DL_MODEL, "") == m.id) dropDownload(app)
            try { fileOf(app, m)?.delete() } catch (_: Exception) { }
            readyPathOf(app, m)?.let { try { it.delete() } catch (_: Exception) { } }
            sp(app).edit().remove(K_READY + m.id).remove(K_PATH + m.id).apply()
            cleanPartial(app)
            val left = ModelCatalog.models.filter { readyFile(app, it) != null }
            if (AiPrefs.modelId == m.id || AiPrefs.modelId.isEmpty()) {
                AiPrefs.modelId = left.maxByOrNull { it.sizeBytes }?.id ?: ""
            }
            if (left.isEmpty()) AiPrefs.userOptOut = true
            AiPrefs.save(app)
            settle(app)
        }
    }

    /** The path that was verified for [m] (may differ from the default file name), or null. */
    private fun readyPathOf(ctx: Context, m: ModelInfo): File? = sp(ctx).getString(K_PATH + m.id, null)?.let { File(it) }

    /**
     * True while a download runs with a network type that differs from the current Wi-Fi-only switch.
     * DownloadManager cannot change it in place, so the UI may offer a restart, but only for a Wi-Fi-only download that is stuck
     * waiting for Wi-Fi while mobile data is now allowed (see ModelLogic.wifiChangeNeedsRestart): a running one is never restarted.
     */
    fun wifiChangeNeedsRestart(ctx: Context): Boolean =
        ModelLogic.wifiChangeNeedsRestart(isBusyNow(), sp(ctx).getBoolean(K_DL_WIFI, true), AiPrefs.wifiOnly, cur is State.WaitingWifi)

    /** For UI, about once per second: refreshes progress while a download is active. */
    fun poll(ctx: Context) {
        if (isBusyNow()) refreshAsync(ctx)
    }

    /** What auto-download fetches: the chosen model, or the pick for this phone stepped down to the biggest one up to 2 GB. */
    private fun autoModel(app: Context): ModelInfo {
        ModelCatalog.byId(AiPrefs.modelId)?.let { return it }
        val rec = ModelCatalog.recommended(app)
        if (rec.sizeBytes <= ModelLogic.AUTO_MAX_BYTES) return rec
        return ModelCatalog.models.filter { it.sizeBytes <= ModelLogic.AUTO_MAX_BYTES && it.paramsB <= rec.paramsB }.maxByOrNull { it.sizeBytes } ?: rec
    }

    /**
     * Call on every app start (off the main thread). Runs once per process, so a screen rotation does not repeat it.
     * Never fetches after a failure (only the manual button does), on non-arm64 devices, or after an opt-out.
     */
    fun autoDownloadIfNeeded(ctx: Context) {
        try {
            if (!autoChecked.compareAndSet(false, true)) return
            val app = ctx.applicationContext
            val arm64 = Build.SUPPORTED_ABIS.contains("arm64-v8a")
            if (!arm64) return // checked first: the native library is not touched on unsupported devices
            if (!LlamaBridge.warmUp()) return // no native library on this device: nothing to download for
            refresh(app)
            val s = cur
            val busy = isBusy(s) || s is State.Verifying || s is State.Failed
            val m = autoModel(app)
            val onWifi = onWifi(app)
            val anyReady = readyIds(app).isNotEmpty()
            if (!ModelLogic.shouldAutoDownload(AiPrefs.enabled, AiPrefs.autoDownload, AiPrefs.userOptOut, busy, anyReady, failCount(app, m), arm64, m.sizeBytes, onWifi)) return
            if (AiPrefs.modelId.isEmpty() || readyFile(app, AiPrefs.selected(app)) == null) AiPrefs.modelId = m.id
            AiPrefs.save(app)
            // a big file goes silently only over Wi-Fi (the request itself forbids mobile data)
            enqueue(app, m, AiPrefs.wifiOnly || m.sizeBytes > ModelLogic.BIG_BYTES)
        } catch (_: Exception) { }
    }
}

/** Russian text for the state, for the UI. */
fun ModelManager.State.label(): String = when (this) {
    is ModelManager.State.NotDownloaded -> "Модель не загружена"
    is ModelManager.State.Queued -> ModelManager.queueNote.ifEmpty { "В очереди на загрузку" }
    is ModelManager.State.WaitingWifi -> "Ждём Wi-Fi для загрузки"
    is ModelManager.State.Downloading -> ModelLogic.progressText(percent, bytes, total)
    is ModelManager.State.Verifying -> "Проверка файла…"
    is ModelManager.State.Ready -> "Модель готова"
    is ModelManager.State.Failed -> message
}
